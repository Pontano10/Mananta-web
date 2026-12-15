package es.mananta.acceso;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.auditoria.ResultadoAuditoria;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Aplica los eventos de usuario de auth-server (S09). La entrega es «al menos una vez» y puede llegar
 * desordenada, así que:
 * <ul>
 *   <li>cada {@code id} se procesa una sola vez (tabla {@code evento_auth});</li>
 *   <li>por persona y tipo de cambio solo se aplica un evento más reciente ({@code timeMs}) que el
 *       último aplicado (tabla {@code evento_auth_ultimo}): uno antiguo que llega tarde no deshace nada.</li>
 * </ul>
 * Efectos:
 * <ul>
 *   <li>{@code user.blocked}: marca el bloqueo de ese ámbito ({@code account} o {@code app}), la persona
 *       queda {@code BLOQUEADO} y se cierran sus sesiones;</li>
 *   <li>{@code user.unblocked}: levanta solo el bloqueo de ese ámbito; vuelve a {@code ACTIVO} si no
 *       queda ningún otro motivo;</li>
 *   <li>{@code user.deleted}: borra su correo y nombre, la bloquea para siempre, da de baja sus
 *       membresías y cierra sus sesiones;</li>
 *   <li>{@code user.email_changed}: el aviso no trae el correo; se consulta en la API de máquina.</li>
 * </ul>
 */
@Component
class EventosAuth {

    /** Evento ya verificado (firma) e interpretado. */
    record Evento(String id, String tipo, String sub, long timeMs, String ambito) {
    }

    enum Resultado {
        APLICADO,
        REPETIDO,
        ANTIGUO,
        IGNORADO
    }

    private static final Logger LOG = LoggerFactory.getLogger(EventosAuth.class);
    private static final Logger LOG_SEGURIDAD = LoggerFactory.getLogger("es.mananta.seguridad");
    private static final int MAX_EMAIL = 320;

    private final JdbcClient jdbc;
    private final CierreSesionesService cierres;
    private final ClienteMaquinaAuth auth;
    private final Auditor auditor;

    EventosAuth(JdbcClient jdbc, CierreSesionesService cierres, ClienteMaquinaAuth auth, Auditor auditor) {
        this.jdbc = jdbc;
        this.cierres = cierres;
        this.auth = auth;
        this.auditor = auditor;
    }

    @Transactional
    Resultado procesar(Evento evento) {
        int nuevo = jdbc.sql("""
                INSERT INTO evento_auth (id, tipo, time_ms, aplicado) VALUES (:id, :tipo, :timeMs, false)
                ON CONFLICT (id) DO NOTHING
                """)
                .param("id", evento.id())
                .param("tipo", evento.tipo())
                .param("timeMs", evento.timeMs())
                .update();
        if (nuevo == 0) {
            LOG.info("Evento de auth-server repetido; sin efecto (evento={})", evento.id());
            return Resultado.REPETIDO;
        }
        String clave = clave(evento);
        if (clave == null || evento.sub() == null) {
            LOG.info("Evento de auth-server sin efecto en Mananta (evento={}, tipo={})", evento.id(), evento.tipo());
            return Resultado.IGNORADO;
        }
        int masReciente = jdbc.sql("""
                INSERT INTO evento_auth_ultimo (sub, clave, time_ms) VALUES (:sub, :clave, :timeMs)
                ON CONFLICT (sub, clave) DO UPDATE SET time_ms = EXCLUDED.time_ms
                 WHERE evento_auth_ultimo.time_ms < EXCLUDED.time_ms
                """)
                .param("sub", evento.sub())
                .param("clave", clave)
                .param("timeMs", evento.timeMs())
                .update();
        if (masReciente == 0) {
            LOG.info("Evento de auth-server más antiguo que el último aplicado; sin efecto (evento={})", evento.id());
            return Resultado.ANTIGUO;
        }
        Optional<UUID> usuario = jdbc.sql("SELECT id FROM usuario WHERE sub = :sub")
                .param("sub", evento.sub())
                .query(UUID.class)
                .optional();
        if (usuario.isEmpty()) {
            // Nunca ha entrado en Mananta: no hay nada que cambiar (el orden queda anotado).
            return Resultado.IGNORADO;
        }
        aplicar(evento, usuario.get());
        jdbc.sql("UPDATE evento_auth SET aplicado = true WHERE id = :id").param("id", evento.id()).update();
        return Resultado.APLICADO;
    }

    /** Borra los identificadores de eventos con más de 30 días (los reintentos llegan antes). */
    @Scheduled(cron = "${mananta.auth.webhook.purga:0 37 3 * * *}", zone = "Europe/Madrid")
    @SchedulerLock(name = "purga-eventos-auth", lockAtMostFor = "PT30M")
    public void purgar() {
        int borrados = jdbc.sql("DELETE FROM evento_auth WHERE recibido < now() - interval '30 days'").update();
        if (borrados > 0) {
            LOG.info("Eventos de auth-server antiguos purgados: {}", borrados);
        }
    }

    /** Tipo de cambio para ordenar: los bloqueos de cada ámbito son independientes. */
    static String clave(Evento evento) {
        return switch (evento.tipo()) {
            case "user.blocked", "user.unblocked" -> "bloqueo_" + ambito(evento);
            case "user.deleted" -> "borrado";
            case "user.email_changed" -> "email";
            default -> null;
        };
    }

    private static String ambito(Evento evento) {
        return "app".equals(evento.ambito()) ? "app" : "account";
    }

    private void aplicar(Evento evento, UUID usuario) {
        switch (evento.tipo()) {
            case "user.blocked" -> {
                bloqueo(usuario, ambito(evento), true);
                int cerradas = cierres.cerrar(evento.sub(), null);
                LOG_SEGURIDAD.info("Persona bloqueada en auth-server (usuario={}, ámbito={}, sesiones cerradas={})",
                        usuario, ambito(evento), cerradas);
                auditar(usuario, "usuario.bloquear_auth", Map.of("ambito", ambito(evento), "sesionesCerradas", cerradas));
            }
            case "user.unblocked" -> {
                bloqueo(usuario, ambito(evento), false);
                LOG_SEGURIDAD.info("Persona desbloqueada en auth-server (usuario={}, ámbito={})", usuario, ambito(evento));
                auditar(usuario, "usuario.desbloquear_auth", Map.of("ambito", ambito(evento)));
            }
            case "user.deleted" -> {
                jdbc.sql("""
                        UPDATE usuario SET email = NULL, nombre = NULL, borrado_auth = now(), estado = 'BLOQUEADO'
                         WHERE id = :id
                        """).param("id", usuario).update();
                int bajas = jdbc.sql("""
                        UPDATE membresia SET estado = 'BAJA', hasta = GREATEST(CURRENT_DATE, desde), actualizado = now()
                         WHERE usuario_id = :id AND estado IN ('ACTIVA', 'BLOQUEADA')
                        """).param("id", usuario).update();
                int cerradas = cierres.cerrar(evento.sub(), null);
                LOG_SEGURIDAD.info("Cuenta borrada en auth-server (usuario={}, membresías de baja={})", usuario, bajas);
                auditar(usuario, "usuario.borrar_auth", Map.of("membresiasDeBaja", bajas, "sesionesCerradas", cerradas));
            }
            case "user.email_changed" -> {
                String email = correoActual(evento.sub());
                if (email != null) {
                    jdbc.sql("UPDATE usuario SET email = :email WHERE id = :id")
                            .param("email", email.length() <= MAX_EMAIL ? email : email.substring(0, MAX_EMAIL))
                            .param("id", usuario)
                            .update();
                    auditar(usuario, "usuario.cambiar_email_auth", Map.of());
                }
            }
            default -> throw new IllegalStateException("Tipo sin efecto: " + evento.tipo());
        }
    }

    private void bloqueo(UUID usuario, String ambito, boolean bloqueado) {
        String columna = "app".equals(ambito) ? "bloqueo_auth_app" : "bloqueo_auth_cuenta";
        jdbc.sql("UPDATE usuario SET " + columna + " = :bloqueado WHERE id = :id")
                .param("bloqueado", bloqueado)
                .param("id", usuario)
                .update();
        // BLOQUEADO mientras quede algún motivo; un desbloqueo solo levanta el suyo.
        jdbc.sql("""
                UPDATE usuario
                   SET estado = CASE WHEN bloqueo_auth_cuenta OR bloqueo_auth_app OR borrado_auth IS NOT NULL
                                     THEN 'BLOQUEADO' ELSE 'ACTIVO' END
                 WHERE id = :id
                """).param("id", usuario).update();
    }

    /** Correo actual según auth-server; {@code null} si ya no está en la aplicación. */
    private String correoActual(String sub) {
        try {
            return auth.persona(sub).email();
        } catch (ErrorAuthServer e) {
            if (e.estado() == 404) {
                return null;
            }
            LOG.warn("No se pudo consultar el correo en auth-server (estado={}, código={})", e.estado(), e.codigo());
            // 503: auth-server reintenta la entrega más tarde (el evento no queda anotado: se deshace todo).
            throw new ExcepcionNegocio(CodigoError.SERVICIO_NO_DISPONIBLE);
        }
    }

    private void auditar(UUID usuario, String accion, Map<String, ?> detalle) {
        auditor.registrarPara(usuario, null, accion, "usuario", usuario, ResultadoAuditoria.EXITO, detalle);
    }
}

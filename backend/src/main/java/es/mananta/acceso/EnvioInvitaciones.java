package es.mananta.acceso;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Outbox de las invitaciones (S09): hace en auth-server lo que indica {@code acceso_pendiente.operacion}
 * ({@code INVITAR} o {@code ANULAR}) y lo reintenta con espera exponencial ante fallos pasajeros
 * ({@code 429} con su {@code Retry-After}, {@code 5xx} y red). Un rechazo definitivo (p. ej.
 * {@code 409 username_in_use}) deja la invitación como fallida con el código de auth-server.
 *
 * <p>Se ejecuta por el planificador y, además, justo después de confirmar una invitación
 * ({@link AvisoEnvioInvitaciones}), para que el correo salga en el momento. ShedLock evita dos envíos a la vez; si coinciden, el segundo no hace
 * nada y lo recoge la siguiente pasada.
 *
 * <p>Trabaja con SQL directo sobre las filas de todas las entidades (como la cola de correo): cada
 * actualización es una sola sentencia condicionada a la operación que se procesó, así que no pisa una
 * anulación hecha mientras tanto.
 */
@Component
class EnvioInvitaciones {

    static final String BLOQUEO = "envio-invitaciones";

    private static final int LOTE = 20;
    private static final int MAX_INTENTOS = 10;
    private static final Duration ESPERA_INICIAL = Duration.ofSeconds(30);
    private static final Duration ESPERA_MAXIMA = Duration.ofHours(1);

    private static final Logger LOG = LoggerFactory.getLogger(EnvioInvitaciones.class);

    private final JdbcClient jdbc;
    private final ClienteMaquinaAuth auth;
    private final TransactionTemplate transaccion;

    EnvioInvitaciones(JdbcClient jdbc, ClienteMaquinaAuth auth, PlatformTransactionManager transacciones) {
        this.jdbc = jdbc;
        this.auth = auth;
        // Cada sentencia en su propia transacción corta, nunca abierta durante la llamada a auth-server.
        // Siempre nueva: tras confirmar otra transacción (aviso inmediato) no hay que unirse a ella.
        this.transaccion = new TransactionTemplate(transacciones);
        this.transaccion.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    private int actualizar(JdbcClient.StatementSpec sentencia) {
        Integer filas = transaccion.execute(estado -> sentencia.update());
        return filas == null ? 0 : filas;
    }

    private record Tarea(UUID id, String operacion, String email, String nombre, String invitacionId, int intentos) {
    }

    @Scheduled(fixedDelayString = "${mananta.invitaciones.intervalo:PT30S}", initialDelayString = "PT25S")
    @SchedulerLock(name = BLOQUEO, lockAtMostFor = "PT10M")
    public void procesar() {
        caducar();
        // Primero las anulaciones: al reenviar, la invitación anterior se anula antes de crear la nueva.
        List<Tarea> lote = transaccion.execute(estado -> jdbc.sql("""
                SELECT id, operacion, email, nombre, invitacion_id, intentos FROM acceso_pendiente
                 WHERE operacion IS NOT NULL AND proximo_intento <= now()
                 ORDER BY CASE operacion WHEN 'ANULAR' THEN 0 ELSE 1 END, proximo_intento, creado
                 LIMIT :lote
                """)
                .param("lote", LOTE)
                .query((fila, n) -> new Tarea(fila.getObject("id", UUID.class), fila.getString("operacion"),
                        fila.getString("email"), fila.getString("nombre"), fila.getString("invitacion_id"),
                        fila.getInt("intentos")))
                .list());
        if (lote == null) {
            return;
        }
        for (Tarea tarea : lote) {
            if ("INVITAR".equals(tarea.operacion())) {
                invitar(tarea);
            } else {
                anular(tarea);
            }
        }
    }

    /** Los accesos pendientes que pasaron su plazo dejan de poder vincularse. */
    void caducar() {
        int caducados = actualizar(jdbc.sql("""
                UPDATE acceso_pendiente
                   SET estado = 'CADUCADO', operacion = NULL, actualizado = now()
                 WHERE estado = 'PENDIENTE' AND caduca <= now()
                """));
        if (caducados > 0) {
            LOG.info("Accesos pendientes caducados: {}", caducados);
        }
    }

    private void invitar(Tarea tarea) {
        String invitacionId;
        try {
            invitacionId = auth.invitar(tarea.email(), tarea.nombre());
        } catch (ErrorAuthServer e) {
            fallo(tarea, e);
            return;
        }
        // Si se anuló mientras se enviaba, queda en cola su anulación en auth-server.
        actualizar(jdbc.sql("""
                UPDATE acceso_pendiente
                   SET invitacion_id = :invitacion, enviado = now(), error = NULL, actualizado = now(),
                       operacion = CASE WHEN estado = 'PENDIENTE' THEN NULL ELSE 'ANULAR' END,
                       intentos = 0, proximo_intento = now()
                 WHERE id = :id AND invitacion_id IS NULL
                """)
                .param("invitacion", invitacionId)
                .param("id", tarea.id())
                );
        LOG.info("Invitación enviada a auth-server (acceso={})", tarea.id());
    }

    private void anular(Tarea tarea) {
        try {
            auth.anular(tarea.invitacionId());
        } catch (ErrorAuthServer e) {
            if (e.estado() != 404) {
                fallo(tarea, e);
                return;
            }
            // 404 invitation_not_found: ya aceptada, caducada o anulada en auth-server. Nada que hacer.
        }
        actualizar(jdbc.sql("""
                UPDATE acceso_pendiente
                   SET operacion = NULL, error = NULL, intentos = 0, actualizado = now()
                 WHERE id = :id AND operacion = 'ANULAR'
                """)
                .param("id", tarea.id())
                );
        LOG.info("Invitación anulada en auth-server (acceso={})", tarea.id());
    }

    private void fallo(Tarea tarea, ErrorAuthServer e) {
        int intentos = tarea.intentos() + 1;
        boolean seguir = e.reintentable() && intentos < MAX_INTENTOS;
        LOG.warn("auth-server rechazó {} (acceso={}, estado={}, código={}, intento={}{})", tarea.operacion(),
                tarea.id(), e.estado(), e.codigo(), intentos, seguir ? "" : ", definitivo");
        Instant proximo = Instant.now().plus(espera(intentos, e.reintentarTras()));
        actualizar(jdbc.sql("""
                UPDATE acceso_pendiente
                   SET intentos = :intentos, proximo_intento = :proximo, error = :error, actualizado = now(),
                       operacion = CASE WHEN :seguir THEN operacion ELSE NULL END
                 WHERE id = :id AND operacion = :operacion
                """)
                .param("intentos", intentos)
                .param("proximo", Timestamp.from(proximo))
                .param("error", e.codigo())
                .param("seguir", seguir)
                .param("id", tarea.id())
                .param("operacion", tarea.operacion()));
    }

    /** 30 s, 1 min, 2 min… hasta 1 h; nunca menos de lo que pida auth-server. */
    static Duration espera(int intentos, Duration pedida) {
        long factor = 1L << Math.min(Math.max(intentos - 1, 0), 20);
        Duration exponencial = ESPERA_INICIAL.multipliedBy(factor);
        if (exponencial.compareTo(ESPERA_MAXIMA) > 0) {
            exponencial = ESPERA_MAXIMA;
        }
        return pedida != null && pedida.compareTo(exponencial) > 0 ? pedida : exponencial;
    }
}

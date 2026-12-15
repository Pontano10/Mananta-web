package es.mananta.acceso;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.api.EstadoAcceso;
import es.mananta.acceso.api.InvitacionResumen;
import es.mananta.acceso.api.NuevaInvitacion;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.auditoria.ResultadoAuditoria;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;

/**
 * Invitaciones a una entidad (S09, ARQUITECTURA §3 «Flujo de acceso de una persona»).
 *
 * <ol>
 *   <li>Quien gestiona la entidad invita a un correo con unos perfiles: se guarda un
 *       {@link AccesoPendiente} y, por la outbox, se pide a auth-server una invitación con el rol
 *       {@value #ROL_AUTH} y {@code allowExisting} (nunca un rol de administración).</li>
 *   <li>La persona crea su cuenta o acepta con la que ya tenía.</li>
 *   <li>En su login, si su correo <strong>verificado</strong> coincide con un acceso pendiente, se le
 *       crea la membresía con esos perfiles ({@link #vincular}).</li>
 * </ol>
 *
 * Todas las operaciones de gestión trabajan sobre la entidad activa del contexto (filtro común).
 */
@Service
public class InvitacionService {

    /** Único rol que Mananta pide en auth-server: acceso genérico. Los perfiles viven en Mananta. */
    static final String ROL_AUTH = "hermano";

    private static final String RECURSO = "acceso_pendiente";
    private static final int MAX_LISTADO = 200;

    private static final Logger LOG = LoggerFactory.getLogger(InvitacionService.class);
    private static final Logger LOG_SEGURIDAD = LoggerFactory.getLogger("es.mananta.seguridad");

    private final AccesoPendienteRepository accesos;
    private final PerfilRepository perfiles;
    private final JdbcClient jdbc;
    private final Auditor auditor;
    private final ApplicationEventPublisher eventos;
    private final Duration validez;
    private final int limitePorHora;

    InvitacionService(AccesoPendienteRepository accesos, PerfilRepository perfiles, JdbcClient jdbc, Auditor auditor,
            ApplicationEventPublisher eventos,
            @Value("${mananta.invitaciones.validez:P7D}") Duration validez,
            @Value("${mananta.invitaciones.limite-por-hora:30}") int limitePorHora) {
        this.accesos = accesos;
        this.perfiles = perfiles;
        this.jdbc = jdbc;
        this.auditor = auditor;
        this.eventos = eventos;
        this.validez = validez;
        this.limitePorHora = limitePorHora;
    }

    /** Aviso para enviar ya, tras confirmar la transacción, lo que haya quedado en la outbox. */
    record InvitacionesEnCola() {
    }

    /** Invitaciones de la entidad activa, de la más reciente a la más antigua. */
    @Transactional(readOnly = true)
    public List<InvitacionResumen> invitaciones() {
        ContextoEntidad.entidadActivaObligatoria();
        return accesos.findAllByOrderByCreadoDesc(Limit.of(MAX_LISTADO)).stream().map(AccesoPendiente::resumen).toList();
    }

    /** Una invitación de la entidad activa; {@code 404} si no existe o es de otra entidad. */
    @Transactional(readOnly = true)
    public InvitacionResumen invitacion(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return accesos.findById(id).map(AccesoPendiente::resumen)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    /**
     * Invita a una persona a la entidad activa. {@code 409 invitacion_duplicada} si ya hay una pendiente
     * para ese correo; {@code 422} si algún perfil no existe en la entidad; {@code 429} si quien invita
     * supera el límite por hora.
     */
    @Transactional
    public InvitacionResumen invitar(NuevaInvitacion nueva) {
        return invitar(nueva, null);
    }

    /**
     * Como {@link #invitar(NuevaInvitacion)}, vinculando la invitación a una ficha de hermano (S15) que
     * quien llama ya ha comprobado que es de la entidad activa (la clave foránea compuesta lo garantiza).
     */
    @Transactional
    InvitacionResumen invitar(NuevaInvitacion nueva, UUID hermanoId) {
        ContextoEntidad.entidadActivaObligatoria();
        UUID quien = ContextoEntidad.usuario()
                .orElseThrow(() -> new IllegalStateException("Invitar exige una persona en el contexto"));
        comprobarLimite(quien);
        String email = normalizar(nueva.email());
        List<String> codigos = List.copyOf(new LinkedHashSet<>(nueva.perfiles()));
        if (!Set.copyOf(perfiles.codigosExistentes(codigos)).containsAll(codigos)) {
            throw new ExcepcionNegocio(CodigoError.VALIDACION, "Algún perfil no existe en esta entidad.");
        }
        AccesoPendiente acceso = guardar(new AccesoPendiente(email, limpiar(nueva.nombre()), hermanoId, codigos, quien,
                Instant.now().plus(validez)));
        auditor.registrar("invitacion.crear", RECURSO, acceso.getId(), hermanoId == null
                ? Map.of("perfiles", String.join(",", codigos))
                : Map.of("perfiles", String.join(",", codigos), "hermano", hermanoId));
        eventos.publishEvent(new InvitacionesEnCola());
        return acceso.resumen();
    }

    /**
     * Reenvía una invitación pendiente o caducada: anula la anterior (también en auth-server) y crea otra
     * igual con un plazo nuevo. {@code 404} si no es de la entidad activa; {@code 409} si ya se aceptó o
     * se anuló.
     */
    @Transactional
    public InvitacionResumen reenviar(UUID id) {
        AccesoPendiente anterior = obligatorio(id);
        if (anterior.getEstado() != EstadoAcceso.PENDIENTE && anterior.getEstado() != EstadoAcceso.CADUCADO) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO, "Esta invitación ya no se puede reenviar.");
        }
        UUID quien = ContextoEntidad.usuario()
                .orElseThrow(() -> new IllegalStateException("Reenviar exige una persona en el contexto"));
        comprobarLimite(quien);
        anterior.anular();
        accesos.saveAndFlush(anterior);
        AccesoPendiente nuevo = guardar(new AccesoPendiente(anterior.getEmail(), anterior.getNombre(),
                anterior.getHermanoId(), anterior.getPerfiles(), quien, Instant.now().plus(validez)));
        auditor.registrar("invitacion.reenviar", RECURSO, nuevo.getId(), Map.of("anterior", anterior.getId()));
        eventos.publishEvent(new InvitacionesEnCola());
        return nuevo.resumen();
    }

    /** Anula una invitación pendiente: el enlace del correo deja de servir. */
    @Transactional
    public InvitacionResumen anular(UUID id) {
        AccesoPendiente acceso = obligatorio(id);
        if (acceso.getEstado() != EstadoAcceso.PENDIENTE) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO, "Solo se puede anular una invitación pendiente.");
        }
        acceso.anular();
        accesos.saveAndFlush(acceso);
        auditor.registrar("invitacion.anular", RECURSO, acceso.getId(), Map.of());
        eventos.publishEvent(new InvitacionesEnCola());
        return acceso.resumen();
    }

    /**
     * Vincula a la persona que acaba de entrar con los accesos pendientes de su correo, en cualquier
     * entidad. Solo con el correo <strong>verificado</strong> por auth-server: sin él no se vincula nada.
     * Crea la membresía si no la tiene y le añade los perfiles del acceso. Devuelve cuántos vinculó.
     */
    @Transactional
    int vincular(UUID usuarioId, String email, Boolean emailVerificado) {
        if (!Boolean.TRUE.equals(emailVerificado) || email == null || email.isBlank()) {
            return 0;
        }
        String normalizado = normalizar(email);
        List<Pendiente> pendientes = jdbc.sql("""
                SELECT id, entidad_id, perfiles, hermano_id FROM acceso_pendiente
                 WHERE email = :email AND estado = 'PENDIENTE' AND caduca > now()
                 ORDER BY creado
                 FOR UPDATE
                """)
                .param("email", normalizado)
                .query((fila, n) -> new Pendiente(fila.getObject("id", UUID.class),
                        fila.getObject("entidad_id", UUID.class),
                        List.of((String[]) fila.getArray("perfiles").getArray()),
                        fila.getObject("hermano_id", UUID.class)))
                .list();
        int vinculados = 0;
        for (Pendiente pendiente : pendientes) {
            UUID membresia = membresiaActiva(usuarioId, pendiente.entidadId());
            if (membresia == null) {
                // Bloqueada en esa entidad (S13): una invitación no levanta el bloqueo ni añade perfiles.
                jdbc.sql("""
                        UPDATE acceso_pendiente SET estado = 'ANULADO', actualizado = now() WHERE id = :id
                        """)
                        .param("id", pendiente.id())
                        .update();
                LOG_SEGURIDAD.info("Invitación descartada: la persona está bloqueada en la entidad (usuario={}, "
                        + "entidad={}, acceso={})", usuarioId, pendiente.entidadId(), pendiente.id());
                auditor.registrarPara(usuarioId, pendiente.entidadId(), "invitacion.aceptar", RECURSO, pendiente.id(),
                        ResultadoAuditoria.DENEGADO, Map.of("motivo", "membresia_bloqueada"));
                continue;
            }
            vinculados++;
            int asignados = jdbc.sql("""
                    INSERT INTO membresia_perfil (membresia_id, perfil_id, entidad_id)
                    SELECT :membresia, p.id, p.entidad_id FROM perfil p
                     WHERE p.entidad_id = :entidad AND p.codigo = ANY(:codigos)
                    ON CONFLICT DO NOTHING
                    """)
                    .param("membresia", membresia)
                    .param("entidad", pendiente.entidadId())
                    .param("codigos", pendiente.perfiles().toArray(String[]::new))
                    .update();
            if (pendiente.hermanoId() != null) {
                vincularFicha(usuarioId, membresia, pendiente);
            }
            jdbc.sql("""
                    UPDATE acceso_pendiente
                       SET estado = 'ACEPTADO', usuario_id = :usuario, aceptado = now(), actualizado = now()
                     WHERE id = :id
                    """)
                    .param("usuario", usuarioId)
                    .param("id", pendiente.id())
                    .update();
            LOG.info("Acceso pendiente vinculado (usuario={}, entidad={}, acceso={})", usuarioId,
                    pendiente.entidadId(), pendiente.id());
            auditor.registrarPara(usuarioId, pendiente.entidadId(), "invitacion.aceptar", RECURSO, pendiente.id(),
                    ResultadoAuditoria.EXITO, Map.of("membresia", membresia, "perfilesAsignados", asignados));
        }
        return vinculados;
    }

    /** Correo tal como se compara: sin espacios a los lados y en minúsculas. */
    static String normalizar(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private record Pendiente(UUID id, UUID entidadId, List<String> perfiles, UUID hermanoId) {
    }

    /**
     * Vincula la membresía con la ficha de la invitación (S15), salvo que la membresía ya tenga otra
     * ficha o la ficha ya tenga otro acceso: entonces el acceso se acepta igual, sin vincular, y se audita.
     */
    private void vincularFicha(UUID usuarioId, UUID membresia, Pendiente pendiente) {
        int vinculadas = jdbc.sql("""
                UPDATE membresia SET hermano_id = :hermano, actualizado = now()
                 WHERE id = :membresia AND entidad_id = :entidad AND hermano_id IS NULL
                   AND NOT EXISTS (SELECT 1 FROM membresia otra
                                    WHERE otra.entidad_id = :entidad AND otra.hermano_id = :hermano
                                      AND otra.estado IN ('ACTIVA', 'BLOQUEADA'))
                """)
                .param("hermano", pendiente.hermanoId())
                .param("membresia", membresia)
                .param("entidad", pendiente.entidadId())
                .update();
        if (vinculadas == 0) {
            LOG.info("Acceso aceptado sin vincular la ficha: ya estaba vinculada (membresia={}, hermano={})",
                    membresia, pendiente.hermanoId());
        }
        auditor.registrarPara(usuarioId, pendiente.entidadId(), "hermano.vincular", "membresia", membresia,
                vinculadas == 0 ? ResultadoAuditoria.DENEGADO : ResultadoAuditoria.EXITO,
                Map.of("hermano", pendiente.hermanoId(), "origen", "invitacion"));
    }

    /** La membresía activa (creándola si no hay ninguna vigente), o {@code null} si está bloqueada. */
    private UUID membresiaActiva(UUID usuarioId, UUID entidadId) {
        jdbc.sql("""
                INSERT INTO membresia (id, entidad_id, usuario_id) VALUES (:id, :entidad, :usuario)
                ON CONFLICT (entidad_id, usuario_id) WHERE estado IN ('ACTIVA', 'BLOQUEADA') DO NOTHING
                """)
                .param("id", UUID.randomUUID())
                .param("entidad", entidadId)
                .param("usuario", usuarioId)
                .update();
        return jdbc.sql("SELECT id FROM membresia WHERE entidad_id = :entidad AND usuario_id = :usuario AND estado = 'ACTIVA'")
                .param("entidad", entidadId)
                .param("usuario", usuarioId)
                .query(UUID.class)
                .optional()
                .orElse(null);
    }

    private AccesoPendiente guardar(AccesoPendiente acceso) {
        if (accesos.existsByEmailAndEstado(acceso.getEmail(), EstadoAcceso.PENDIENTE)) {
            throw new ExcepcionNegocio(CodigoError.INVITACION_DUPLICADA);
        }
        try {
            return accesos.saveAndFlush(acceso);
        } catch (DataIntegrityViolationException e) {
            // Dos invitaciones simultáneas al mismo correo: el índice único decide.
            throw new ExcepcionNegocio(CodigoError.INVITACION_DUPLICADA);
        }
    }

    private void comprobarLimite(UUID quien) {
        if (accesos.creadasPorDesde(quien, Instant.now().minus(Duration.ofHours(1))) >= limitePorHora) {
            LOG_SEGURIDAD.warn("Límite de invitaciones por hora alcanzado (usuario={})", quien);
            auditor.registrarDenegado("invitacion.crear", RECURSO, null, Map.of("motivo", "limite_por_hora"));
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
    }

    private AccesoPendiente obligatorio(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return accesos.bloquear(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static String limpiar(String nombre) {
        return nombre == null || nombre.isBlank() ? null : nombre.strip();
    }
}

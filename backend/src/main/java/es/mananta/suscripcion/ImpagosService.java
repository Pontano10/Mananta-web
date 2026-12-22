package es.mananta.suscripcion;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import es.mananta.acceso.MembresiaService;
import es.mananta.acceso.api.PersonaConPerfil;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.correo.CorreoNuevo;
import es.mananta.comun.correo.ServicioCorreo;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.EntidadResumen;
import es.mananta.entidad.api.EstadoEntidad;
import es.mananta.suscripcion.api.ConfiguracionImpagos;
import es.mananta.suscripcion.api.ImpagoEntidad;

/**
 * Impago de la cuota de Mananta (S40). Una entidad está en impago mientras tenga alguna cuota devuelta por el banco
 * sin cobrar ({@code devuelta_el} con la cuota en {@code DEVUELTA}, {@code PENDIENTE} o {@code REMESADA}). La revisión
 * abre el impago y avisa a los Administradores, repite el aviso cada N días, pasa la entidad a {@code SOLO_LECTURA}
 * al acabar la gracia (una sola vez por impago) y, cuando la deuda se resuelve, cierra el impago y reactiva la entidad
 * si el bloqueo lo puso el impago. La suspensión total la decide el SuperAdmin. Nunca se borran datos.
 */
@Service
public class ImpagosService {

    static final String MOTIVO_SOLO_LECTURA = "Impago de la cuota de Mananta";
    static final String MOTIVO_REACTIVACION = "Cuota de Mananta pagada";
    static final int GRACIA_DEFECTO = 30;
    static final int AVISO_DEFECTO = 7;
    private static final String RECURSO = "suscripcion_impago";
    private static final Logger LOG = LoggerFactory.getLogger(ImpagosService.class);

    /** Qué cuenta cada correo de impago (plantilla {@code impago}). */
    enum TipoAviso {
        INICIO, RECORDATORIO, SOLO_LECTURA, SUSPENDIDA, RESUELTO, REACTIVADA
    }

    private record Deuda(int cuotas, BigDecimal importe, LocalDate primera) {
    }

    private record Abierto(UUID id, LocalDate graciaDesde, LocalDate ultimoAviso, OffsetDateTime soloLectura,
            boolean bloqueoAutomatico, OffsetDateTime suspendida, OffsetDateTime cambioManual) {
    }

    private final JdbcClient jdbc;
    private final EntidadService entidades;
    private final MembresiaService membresias;
    private final ServicioCorreo correo;
    private final Auditor auditor;
    private final TransactionTemplate transaccion;
    private final String urlPublica;

    ImpagosService(JdbcClient jdbc, EntidadService entidades, MembresiaService membresias, ServicioCorreo correo,
            Auditor auditor, PlatformTransactionManager transacciones,
            @Value("${mananta.url-publica:}") String urlPublica) {
        this.jdbc = jdbc;
        this.entidades = entidades;
        this.membresias = membresias;
        this.correo = correo;
        this.auditor = auditor;
        this.transaccion = new TransactionTemplate(transacciones);
        this.urlPublica = urlPublica == null ? "" : urlPublica.strip().replaceAll("/+$", "");
    }

    // --- Configuración --------------------------------------------------------------------------------------------

    public ConfiguracionImpagos configuracion() {
        return jdbc.sql("SELECT impago_dias_gracia, impago_dias_aviso FROM suscripcion_configuracion WHERE id = 1")
                .query((rs, n) -> new ConfiguracionImpagos(rs.getInt(1), rs.getInt(2))).optional()
                .orElse(new ConfiguracionImpagos(GRACIA_DEFECTO, AVISO_DEFECTO));
    }

    @Transactional
    public ConfiguracionImpagos configurar(ConfiguracionImpagos nueva) {
        ConfiguracionImpagos antes = configuracion();
        jdbc.sql("""
                INSERT INTO suscripcion_configuracion (id, impago_dias_gracia, impago_dias_aviso) VALUES (1, :g, :a)
                ON CONFLICT (id) DO UPDATE SET impago_dias_gracia = :g, impago_dias_aviso = :a, actualizado = now()""")
                .param("g", nueva.diasGracia()).param("a", nueva.diasAviso()).update();
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("diasGraciaAnterior", antes.diasGracia());
        detalle.put("diasGracia", nueva.diasGracia());
        detalle.put("diasAvisoAnterior", antes.diasAviso());
        detalle.put("diasAviso", nueva.diasAviso());
        auditor.registrar("suscripcion.impagos_configurar", "suscripcion", null, detalle);
        return configuracion();
    }

    // --- Consultas ------------------------------------------------------------------------------------------------

    /** Impagos abiertos de todas las entidades, del más antiguo al más reciente. */
    public List<ImpagoEntidad> abiertos() {
        List<ImpagoEntidad> filas = jdbc.sql(SELECT + " WHERE i.estado = 'ABIERTO' ORDER BY i.inicio, i.creado")
                .param("gracia", GRACIA_DEFECTO).query(this::impago).list();
        return conNombres(filas);
    }

    /** Impago abierto de una entidad, si tiene. */
    public Optional<ImpagoEntidad> abierto(UUID entidadId) {
        return jdbc.sql(SELECT + " WHERE i.estado = 'ABIERTO' AND i.entidad_id = :e")
                .param("gracia", GRACIA_DEFECTO).param("e", entidadId).query(this::impago).optional()
                .map(i -> conNombres(List.of(i)).getFirst());
    }

    // --- Revisión -------------------------------------------------------------------------------------------------

    /** Revisa todas al momento (tras cargar una remesa). No llamar dentro de una transacción. */
    public int revisarTodas() {
        return revisarTodas(SuscripcionService.hoy());
    }

    /**
     * Revisa las entidades con deuda o con un impago abierto. Una que falle no para las demás.
     *
     * @return cuántas entidades se han revisado sin error
     */
    int revisarTodas(LocalDate hoy) {
        Set<UUID> ids = new LinkedHashSet<>(jdbc.sql("""
                SELECT DISTINCT entidad_id FROM suscripcion_cuota
                 WHERE devuelta_el IS NOT NULL AND estado IN ('DEVUELTA', 'PENDIENTE', 'REMESADA')""")
                .query(UUID.class).list());
        ids.addAll(jdbc.sql("SELECT entidad_id FROM suscripcion_impago WHERE estado = 'ABIERTO'")
                .query(UUID.class).list());
        int revisadas = 0;
        for (UUID id : ids) {
            try {
                revisar(id, hoy);
                revisadas++;
            } catch (RuntimeException e) {
                LOG.warn("No se pudo revisar el impago de una entidad (entidad={})", id, e);
            }
        }
        return revisadas;
    }

    /** Revisa una entidad al momento (tras devolver, cargar o resolver una cuota). No llamar dentro de una transacción. */
    public void revisar(UUID entidadId) {
        try {
            revisar(entidadId, SuscripcionService.hoy());
        } catch (RuntimeException e) {
            // La revisión horaria lo volverá a intentar; la acción del SuperAdmin ya está hecha.
            LOG.warn("No se pudo revisar el impago de una entidad (entidad={})", entidadId, e);
        }
    }

    void revisar(UUID entidadId, LocalDate hoy) {
        // La entidad se fija antes de abrir la transacción para que valga el filtro común.
        ContextoEntidad.ejecutarPara(entidadId, () -> transaccion.execute(estado -> {
            revisarEn(entidadId, hoy);
            return null;
        }));
    }

    private void revisarEn(UUID entidadId, LocalDate hoy) {
        bloquearImpago(entidadId);
        // Estado leído con la fila bloqueada: un cambio manual a la vez espera y no se pisa (E9).
        EntidadResumen entidad = entidades.bloquear(entidadId).orElse(null);
        if (entidad == null) {
            return;
        }
        Deuda deuda = deuda(entidadId);
        Abierto abierto = jdbc.sql("""
                SELECT id, gracia_desde, ultimo_aviso, solo_lectura, bloqueo_automatico, suspendida, cambio_manual
                  FROM suscripcion_impago WHERE entidad_id = :e AND estado = 'ABIERTO' FOR UPDATE""")
                .param("e", entidadId)
                .query((rs, n) -> new Abierto(rs.getObject(1, UUID.class), rs.getObject(2, LocalDate.class),
                        rs.getObject(3, LocalDate.class), rs.getObject(4, OffsetDateTime.class), rs.getBoolean(5),
                        rs.getObject(6, OffsetDateTime.class), rs.getObject(7, OffsetDateTime.class)))
                .optional().orElse(null);
        EstadoEntidad estado = entidad.estado();
        if (deuda.cuotas() == 0) {
            if (abierto != null) {
                resolver(entidadId, abierto, estado, deuda, hoy);
            }
            return;
        }
        ConfiguracionImpagos config = configuracion();
        boolean nuevo = abierto == null;
        if (nuevo) {
            UUID id = UUID.randomUUID();
            // La gracia cuenta desde hoy si la devolución se anota tarde: nunca se bloquea sin el aviso previo (E9).
            LocalDate graciaDesde = deuda.primera().isAfter(hoy) ? deuda.primera() : hoy;
            jdbc.sql("""
                    INSERT INTO suscripcion_impago (id, entidad_id, inicio, gracia_desde) VALUES (:id, :e, :i, :g)""")
                    .param("id", id).param("e", entidadId).param("i", deuda.primera()).param("g", graciaDesde).update();
            auditor.registrar("suscripcion_impago.abrir", RECURSO, id, Map.of("inicio", deuda.primera().toString(),
                    "graciaDesde", graciaDesde.toString(), "cuotas", deuda.cuotas(), "importe",
                    deuda.importe().toPlainString()));
            abierto = new Abierto(id, graciaDesde, null, null, false, null, null);
        }
        LocalDate limite = abierto.graciaDesde().plusDays(config.diasGracia());
        if (abierto.soloLectura() == null && abierto.suspendida() == null && !hoy.isBefore(limite)) {
            boolean bloquea = estado == EstadoEntidad.ACTIVA;
            if (bloquea) {
                cambiarEstado(entidadId, estado, EstadoEntidad.SOLO_LECTURA, MOTIVO_SOLO_LECTURA);
            }
            // Si bloquea, el estado vuelve a ser cosa del impago: se olvida un cambio manual anterior.
            jdbc.sql("""
                    UPDATE suscripcion_impago SET solo_lectura = now(), bloqueo_automatico = :b,
                           cambio_manual = CASE WHEN :b THEN NULL ELSE cambio_manual END WHERE id = :id""")
                    .param("b", bloquea).param("id", abierto.id()).update();
            auditor.registrar("suscripcion_impago.solo_lectura", RECURSO, abierto.id(),
                    Map.of("bloqueada", bloquea, "estadoEntidad", estado.name()));
            if (bloquea) {
                avisar(abierto.id(), TipoAviso.SOLO_LECTURA, deuda, limite, hoy);
                return;
            }
        }
        if (nuevo) {
            avisar(abierto.id(), TipoAviso.INICIO, deuda, limite, hoy);
            return;
        }
        boolean toca = config.diasAviso() > 0 && (abierto.ultimoAviso() == null
                || !hoy.isBefore(abierto.ultimoAviso().plusDays(config.diasAviso())));
        if (toca && estado != EstadoEntidad.SUSPENDIDA) {
            boolean pendienteDeBloqueo = abierto.soloLectura() == null && abierto.suspendida() == null;
            avisar(abierto.id(), TipoAviso.RECORDATORIO, deuda, pendienteDeBloqueo ? limite : null, hoy);
        }
    }

    private void resolver(UUID entidadId, Abierto abierto, EstadoEntidad estado, Deuda deuda, LocalDate hoy) {
        // Si el SuperAdmin cambió el estado a mano después del bloqueo, ese cambio manda y no se deshace solo (E9).
        boolean reactivar = abierto.cambioManual() == null
                && ((estado == EstadoEntidad.SOLO_LECTURA && abierto.bloqueoAutomatico())
                        || (estado == EstadoEntidad.SUSPENDIDA && abierto.suspendida() != null));
        if (reactivar) {
            cambiarEstado(entidadId, estado, EstadoEntidad.ACTIVA, MOTIVO_REACTIVACION);
        }
        jdbc.sql("UPDATE suscripcion_impago SET estado = 'RESUELTO', resuelto = now(), reactivada = :r WHERE id = :id")
                .param("r", reactivar).param("id", abierto.id()).update();
        auditor.registrar("suscripcion_impago.resolver", RECURSO, abierto.id(),
                Map.of("reactivada", reactivar, "estadoEntidad", estado.name()));
        avisar(abierto.id(), reactivar ? TipoAviso.REACTIVADA : TipoAviso.RESUELTO, deuda, null, hoy);
    }

    // --- Suspensión -----------------------------------------------------------------------------------------------

    /** El SuperAdmin suspende una entidad con un impago abierto. Se reactivará sola cuando pague. */
    public ImpagoEntidad suspender(UUID impagoId, String motivo) {
        UUID entidadId = jdbc.sql("SELECT entidad_id FROM suscripcion_impago WHERE id = :id").param("id", impagoId)
                .query(UUID.class).optional().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        String texto = motivo.strip();
        ContextoEntidad.ejecutarPara(entidadId, () -> transaccion.execute(s -> {
            bloquearImpago(entidadId);
            String estadoImpago = jdbc.sql("SELECT estado FROM suscripcion_impago WHERE id = :id FOR UPDATE")
                    .param("id", impagoId).query(String.class).single();
            if (!"ABIERTO".equals(estadoImpago)) {
                throw new ExcepcionNegocio(CodigoError.IMPAGO_NO_ABIERTO);
            }
            EstadoEntidad estado = entidades.bloquear(entidadId).map(EntidadResumen::estado)
                    .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
            if (estado == EstadoEntidad.SUSPENDIDA) {
                throw new ExcepcionNegocio(CodigoError.ENTIDAD_YA_SUSPENDIDA);
            }
            cambiarEstado(entidadId, estado, EstadoEntidad.SUSPENDIDA, texto, false);
            jdbc.sql("""
                    UPDATE suscripcion_impago SET suspendida = now(), suspendida_por = :u, suspension_motivo = :m,
                           cambio_manual = NULL WHERE id = :id""")
                    .param("u", ContextoEntidad.usuario().orElse(null)).param("m", texto).param("id", impagoId).update();
            auditor.registrar("suscripcion_impago.suspender", RECURSO, impagoId,
                    Map.of("motivo", texto, "estadoAnterior", estado.name()));
            avisar(impagoId, TipoAviso.SUSPENDIDA, deuda(entidadId), null, SuscripcionService.hoy());
            return null;
        }));
        return abierto(entidadId).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    /**
     * Anota que el SuperAdmin ha cambiado a mano el estado de una entidad (desde su ficha, no desde el panel de
     * impagos). Comparte cerrojo con la revisión para que esta no pise el cambio, y el impago abierto ya no deshará
     * ese estado al resolverse ni volverá a bloquear. Llamar dentro de la transacción del cambio y antes de él.
     */
    @Transactional
    public void registrarCambioManual(UUID entidadId) {
        bloquearImpago(entidadId);
        int marcados = jdbc.sql("""
                UPDATE suscripcion_impago SET cambio_manual = now() WHERE entidad_id = :e AND estado = 'ABIERTO'""")
                .param("e", entidadId).update();
        if (marcados > 0) {
            LOG.info("Cambio de estado manual con un impago abierto (entidad={})", entidadId);
        }
    }

    // --- Auxiliares -----------------------------------------------------------------------------------------------

    private void bloquearImpago(UUID entidadId) {
        jdbc.sql("SELECT count(*) FROM (SELECT pg_advisory_xact_lock(hashtext(:k))) x")
                .param("k", "impago:" + entidadId).query(Long.class).single();
    }

    private Deuda deuda(UUID entidadId) {
        return jdbc.sql("""
                SELECT count(*), COALESCE(sum(importe), 0), min(devuelta_el) FROM suscripcion_cuota
                 WHERE entidad_id = :e AND devuelta_el IS NOT NULL AND estado IN ('DEVUELTA', 'PENDIENTE', 'REMESADA')""")
                .param("e", entidadId)
                .query((rs, n) -> new Deuda(rs.getInt(1), rs.getBigDecimal(2), rs.getObject(3, LocalDate.class)))
                .single();
    }

    private void cambiarEstado(UUID entidadId, EstadoEntidad antes, EstadoEntidad despues, String motivo) {
        cambiarEstado(entidadId, antes, despues, motivo, true);
    }

    private void cambiarEstado(UUID entidadId, EstadoEntidad antes, EstadoEntidad despues, String motivo,
            boolean automatico) {
        entidades.cambiarEstado(entidadId, despues, motivo, null);
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("anterior", antes);
        detalle.put("nuevo", despues);
        detalle.put("motivo", motivo);
        detalle.put("automatico", automatico);
        detalle.put("impago", true);
        auditor.registrar("entidad.cambiar_estado", "entidad", entidadId, detalle);
    }

    /** Encola el correo a los Administradores de la entidad activa y anota el aviso en el impago. */
    private void avisar(UUID impagoId, TipoAviso tipo, Deuda deuda, LocalDate limite, LocalDate hoy) {
        Map<String, String> destinatarios = new LinkedHashMap<>();
        for (PersonaConPerfil persona : membresias.administradores()) {
            if (persona.email() != null) {
                String email = persona.email().strip().toLowerCase(Locale.ROOT);
                if (ServicioCorreo.direccionValida(email)) {
                    destinatarios.putIfAbsent(email, persona.nombre());
                }
            }
        }
        // El nombre de la entidad en el asunto: quien administra varias sabe cuál es (E9).
        String nombreEntidad = entidades.buscar(ContextoEntidad.entidadActivaObligatoria())
                .map(EntidadResumen::nombre).orElse("");
        String asunto = correo.texto("impago.asunto." + tipo.name(), nombreEntidad);
        String enlace = urlPublica.isEmpty() ? "" : urlPublica + "/gestion/configuracion";
        destinatarios.forEach((email, nombre) -> {
            Map<String, Object> variables = new HashMap<>();
            variables.put("nombrePersona", nombre == null ? "" : nombre);
            variables.put("tipo", tipo.name());
            variables.put("cuotas", deuda.cuotas());
            variables.put("importe", TextosImpago.importe(deuda.importe()) + " €");
            variables.put("limite", limite == null ? "" : TextosImpago.fecha(limite));
            variables.put("enlace", enlace);
            correo.encolar(new CorreoNuevo(email, asunto, "impago", variables));
        });
        jdbc.sql("UPDATE suscripcion_impago SET avisos = avisos + 1, ultimo_aviso = :h WHERE id = :id")
                .param("h", hoy).param("id", impagoId).update();
        auditor.registrar("suscripcion_impago.aviso", RECURSO, impagoId,
                Map.of("tipo", tipo.name(), "destinatarios", destinatarios.size()));
    }

    private static final String SELECT = """
            SELECT i.id, i.entidad_id, i.inicio, i.solo_lectura, i.suspendida, i.avisos, i.ultimo_aviso,
                   (SELECT count(*) FROM suscripcion_cuota c WHERE c.entidad_id = i.entidad_id
                       AND c.devuelta_el IS NOT NULL AND c.estado IN ('DEVUELTA', 'PENDIENTE', 'REMESADA')) AS cuotas,
                   (SELECT COALESCE(sum(c.importe), 0) FROM suscripcion_cuota c WHERE c.entidad_id = i.entidad_id
                       AND c.devuelta_el IS NOT NULL AND c.estado IN ('DEVUELTA', 'PENDIENTE', 'REMESADA')) AS importe,
                   i.gracia_desde + (SELECT COALESCE(max(impago_dias_gracia), :gracia) FROM suscripcion_configuracion)
                       AS limite
              FROM suscripcion_impago i""";

    private ImpagoEntidad impago(ResultSet rs, int n) throws SQLException {
        LocalDate inicio = rs.getObject(3, LocalDate.class);
        return new ImpagoEntidad(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), null, null, inicio,
                Math.max(0, ChronoUnit.DAYS.between(inicio, SuscripcionService.hoy())), rs.getInt(8),
                rs.getBigDecimal(9), rs.getObject(10, LocalDate.class), rs.getObject(4, OffsetDateTime.class),
                rs.getObject(5, OffsetDateTime.class), rs.getInt(6), rs.getObject(7, LocalDate.class));
    }

    /** Pone el nombre y el estado de cada entidad (los da el módulo entidad: aquí no se lee su tabla). */
    private List<ImpagoEntidad> conNombres(List<ImpagoEntidad> impagos) {
        Map<UUID, EntidadResumen> porId = entidades.buscar(impagos.stream().map(ImpagoEntidad::entidadId)
                .collect(Collectors.toSet())).stream().collect(Collectors.toMap(EntidadResumen::id, e -> e));
        return impagos.stream().map(i -> {
            EntidadResumen e = porId.get(i.entidadId());
            return new ImpagoEntidad(i.id(), i.entidadId(), e == null ? null : e.nombre(),
                    e == null ? null : e.estado(), i.inicio(), i.dias(), i.cuotas(), i.importe(), i.limite(),
                    i.soloLectura(), i.suspendida(), i.avisos(), i.ultimoAviso());
        }).toList();
    }
}

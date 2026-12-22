package es.mananta.suscripcion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.ContactosCensoService;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.EntidadDetalle;
import es.mananta.entidad.api.EntidadListada;
import es.mananta.entidad.api.EstadoEntidad;
import es.mananta.entidad.api.FiltroEntidades;
import es.mananta.suscripcion.api.CuotaMensual;
import es.mananta.suscripcion.api.ResumenSuscripciones;
import es.mananta.suscripcion.api.SuscripcionEntidad;
import es.mananta.suscripcion.api.TramoPlan;

/**
 * Suscripción de cada entidad (S38): su plan, desde cuándo está activa y la cuota mensual que le toca hoy según sus
 * hermanos activos. El SuperAdmin ve y cambia la de cualquier entidad; la entidad ve solo la suya, la de la sesión.
 *
 * <p>El recuento de hermanos se hace dentro de la entidad con {@link ContextoEntidad#ejecutarPara} y antes de abrir
 * ninguna transacción, para que valga el filtro común de entidad: por eso los métodos que cuentan no son
 * {@code @Transactional}.
 */
@Service
public class SuscripcionService {

    static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    static final int MAX_RESUMEN = 1000;

    private final JdbcClient jdbc;
    private final PlanesService planes;
    private final EntidadService entidades;
    private final ContactosCensoService censo;
    private final Auditor auditor;
    private final ImpagosService impagos;

    SuscripcionService(JdbcClient jdbc, PlanesService planes, EntidadService entidades, ContactosCensoService censo,
            Auditor auditor, ImpagosService impagos) {
        this.impagos = impagos;
        this.jdbc = jdbc;
        this.planes = planes;
        this.entidades = entidades;
        this.censo = censo;
        this.auditor = auditor;
    }

    static LocalDate hoy() {
        return LocalDate.now(MADRID);
    }

    /** Fin de la prueba de un alta nueva: hoy más los días configurados. */
    public LocalDate finPruebaPorDefecto() {
        return hoy().plusDays(planes.configuracion().diasPrueba());
    }

    /**
     * Registra la suscripción de una entidad recién creada con el plan por defecto (si lo hay). Va en la transacción
     * del alta. Devuelve el plan asignado.
     */
    @Transactional
    public Optional<UUID> darDeAlta(UUID entidadId) {
        UUID plan = planes.configuracion().planPorDefectoId();
        jdbc.sql("""
                INSERT INTO suscripcion_entidad (entidad_id, plan_id) VALUES (:e, :p)
                ON CONFLICT (entidad_id) DO NOTHING""")
                .param("e", entidadId).param("p", plan).update();
        return Optional.ofNullable(plan);
    }

    /**
     * Anota el cambio de estado de una entidad: al pasar de {@code PRUEBA} a otro estado guarda {@code activa_desde}
     * (si no lo tenía); al volver a {@code PRUEBA} lo borra.
     */
    @Transactional
    public void registrarCambioEstado(UUID entidadId, EstadoEntidad antes, EstadoEntidad despues, LocalDate fecha) {
        if (despues == EstadoEntidad.PRUEBA) {
            jdbc.sql("""
                    INSERT INTO suscripcion_entidad (entidad_id) VALUES (:e)
                    ON CONFLICT (entidad_id) DO UPDATE SET activa_desde = NULL, actualizado = now()""")
                    .param("e", entidadId).update();
        } else if (antes == EstadoEntidad.PRUEBA) {
            jdbc.sql("""
                    INSERT INTO suscripcion_entidad (entidad_id, activa_desde) VALUES (:e, :f)
                    ON CONFLICT (entidad_id) DO UPDATE
                       SET activa_desde = COALESCE(suscripcion_entidad.activa_desde, :f), actualizado = now()""")
                    .param("e", entidadId).param("f", fecha).update();
        }
    }

    /** Cambia el plan de una entidad (nulo la deja sin plan). Lo audita dentro de la entidad. */
    @Transactional
    public void cambiarPlan(UUID entidadId, UUID planId) {
        entidades.detalle(entidadId).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        String nombreNuevo = planId == null ? null : planes.nombre(planId)
                .orElseThrow(() -> ExcepcionNegocio.campoInvalido("planId", "El plan no existe."));
        UUID anterior = planDe(entidadId).orElse(null);
        jdbc.sql("""
                INSERT INTO suscripcion_entidad (entidad_id, plan_id) VALUES (:e, :p)
                ON CONFLICT (entidad_id) DO UPDATE SET plan_id = :p, actualizado = now()""")
                .param("e", entidadId).param("p", planId).update();
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("anterior", anterior == null ? "—" : planes.nombre(anterior).orElse(anterior.toString()));
        detalle.put("nuevo", nombreNuevo == null ? "—" : nombreNuevo);
        ContextoEntidad.ejecutarPara(entidadId, () -> {
            auditor.registrar("suscripcion.cambiar_plan", "suscripcion_entidad", entidadId, detalle);
            return null;
        });
    }

    /** Suscripción de cualquier entidad, para el SuperAdmin; {@code 404} si no existe. */
    public SuscripcionEntidad de(UUID entidadId) {
        EntidadDetalle entidad = entidades.detalle(entidadId)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        return componer(entidad);
    }

    /** Suscripción de la entidad activa de la sesión (nunca de otra). */
    public SuscripcionEntidad deLaEntidadActiva() {
        UUID entidadId = ContextoEntidad.entidadActivaObligatoria();
        EntidadDetalle entidad = entidades.detalle(entidadId)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        return componer(entidad);
    }

    /** Cuota de hoy de cada entidad y total mensual previsto de las activas. */
    public ResumenSuscripciones resumen() {
        List<EntidadListada> todas = entidades.listar(new FiltroEntidades(null, null, null),
                PageRequest.of(0, MAX_RESUMEN + 1, Sort.by("nombre").ascending().and(Sort.by("id")))).getContent();
        if (todas.size() > MAX_RESUMEN) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_ENTIDADES);
        }
        List<ResumenSuscripciones.Fila> filas = new ArrayList<>();
        BigDecimal activas = BigDecimal.ZERO.setScale(2);
        BigDecimal enPrueba = BigDecimal.ZERO.setScale(2);
        for (EntidadListada e : todas) {
            CuotaMensual cuota = cuota(e.id(), planDe(e.id()).orElse(null));
            filas.add(new ResumenSuscripciones.Fila(e.id(), e.nombre(), e.tipo(), e.estado(), cuota));
            if (cuota.importe() != null) {
                if (e.estado() == EstadoEntidad.ACTIVA) {
                    activas = activas.add(cuota.importe());
                } else if (e.estado() == EstadoEntidad.PRUEBA) {
                    enPrueba = enPrueba.add(cuota.importe());
                }
            }
        }
        return new ResumenSuscripciones(filas, activas, enPrueba);
    }

    /** {@code activa_desde} de todas las entidades que ya lo tienen, de una vez (para planificar la remesa). */
    Map<UUID, LocalDate> activasDesde() {
        Map<UUID, LocalDate> mapa = new HashMap<>();
        jdbc.sql("SELECT entidad_id, activa_desde FROM suscripcion_entidad WHERE activa_desde IS NOT NULL")
                .query((rs, n) -> mapa.put(rs.getObject(1, UUID.class), rs.getObject(2, LocalDate.class))).list();
        return mapa;
    }

    /** Fecha desde la que la entidad está activa (fin de la prueba), si ya lo está. Para el cobro (S39). */
    public Optional<LocalDate> activaDesde(UUID entidadId) {
        return jdbc.sql("SELECT activa_desde FROM suscripcion_entidad WHERE entidad_id = :e")
                .param("e", entidadId).query((rs, n) -> rs.getObject(1, LocalDate.class)).optional()
                .flatMap(Optional::ofNullable);
    }

    /**
     * Cuota de hoy de una entidad, para generar su cuota mensual (S39). Cuenta los hermanos dentro de la entidad: no
     * llamar desde dentro de una transacción ya abierta.
     */
    CuotaMensual cuotaActual(UUID entidadId) {
        return cuota(entidadId, planDe(entidadId).orElse(null));
    }

    private SuscripcionEntidad componer(EntidadDetalle entidad) {
        UUID plan = planDe(entidad.id()).orElse(null);
        List<TramoPlan> tramos = plan == null ? List.of() : planes.tramos(plan);
        return new SuscripcionEntidad(entidad.id(), entidad.estado(), entidad.finPrueba(),
                activaDesde(entidad.id()).orElse(null), tramos, cuota(entidad.id(), plan, tramos),
                impagos.abierto(entidad.id()).orElse(null));
    }

    private CuotaMensual cuota(UUID entidadId, UUID plan) {
        return cuota(entidadId, plan, plan == null ? List.of() : planes.tramos(plan));
    }

    private CuotaMensual cuota(UUID entidadId, UUID plan, List<TramoPlan> tramos) {
        long hermanos = ContextoEntidad.ejecutarPara(entidadId, censo::contarActivos);
        if (plan == null || tramos.isEmpty()) {
            return new CuotaMensual(null, null, hermanos, null, null);
        }
        int tramo = PlanesService.tramoPara(tramos, hermanos);
        return new CuotaMensual(plan, planes.nombre(plan).orElse(null), hermanos, tramo,
                tramos.get(tramo - 1).importe());
    }

    private Optional<UUID> planDe(UUID entidadId) {
        return jdbc.sql("SELECT plan_id FROM suscripcion_entidad WHERE entidad_id = :e")
                .param("e", entidadId).query((rs, n) -> rs.getObject(1, UUID.class)).optional()
                .flatMap(Optional::ofNullable);
    }
}

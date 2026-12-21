package es.mananta.suscripcion;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.EntidadService;
import es.mananta.suscripcion.api.AcreedorMananta;
import es.mananta.suscripcion.api.CobrosDeLaEntidad;
import es.mananta.suscripcion.api.CuotaEntidad;
import es.mananta.suscripcion.api.EstadoCuotaMensual;
import es.mananta.suscripcion.api.PaginaCuotas;

/**
 * Cuotas mensuales de las entidades fuera de la remesa (S39): listado para el SuperAdmin, las tres salidas de una
 * cuota pendiente o devuelta (volver a cobrar, cobrada por transferencia, anular) y lo que ve cada entidad.
 */
@Service
public class CuotasService {

    static final int TAMANO_PAGINA = 50;
    static final int CUOTAS_DE_LA_ENTIDAD = 24;
    private static final String RECURSO = "suscripcion_cuota";

    private final JdbcClient jdbc;
    private final MandatosEntidadService mandatos;
    private final EntidadService entidades;
    private final Auditor auditor;

    CuotasService(JdbcClient jdbc, MandatosEntidadService mandatos, EntidadService entidades, Auditor auditor) {
        this.jdbc = jdbc;
        this.mandatos = mandatos;
        this.entidades = entidades;
        this.auditor = auditor;
    }

    /**
     * Cuotas de todas las entidades o de una, de un estado o de todos. Sin estado ni entidad, solo las que hay que
     * resolver (pendientes y devueltas).
     */
    public PaginaCuotas listar(UUID entidadId, EstadoCuotaMensual estado, int pagina) {
        if (pagina < 0) {
            throw new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
        }
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (entidadId != null) {
            where.append(" AND c.entidad_id = :e");
        }
        if (estado != null) {
            where.append(" AND c.estado = :s");
        } else if (entidadId == null) {
            where.append(" AND c.estado IN ('PENDIENTE', 'DEVUELTA')");
        }
        JdbcClient.StatementSpec cuenta = jdbc.sql("SELECT count(*) FROM suscripcion_cuota c" + where);
        JdbcClient.StatementSpec filas = jdbc.sql(SELECT + where + " ORDER BY c.mes DESC, c.entidad_id, c.id LIMIT :l OFFSET :o")
                .param("l", TAMANO_PAGINA).param("o", (long) pagina * TAMANO_PAGINA);
        if (entidadId != null) {
            cuenta = cuenta.param("e", entidadId);
            filas = filas.param("e", entidadId);
        }
        if (estado != null) {
            cuenta = cuenta.param("s", estado.name());
            filas = filas.param("s", estado.name());
        }
        return new PaginaCuotas(conNombres(filas.query(CuotasService::cuota).list()), cuenta.query(Long.class).single(), pagina,
                TAMANO_PAGINA);
    }

    /** Una cuota devuelta vuelve a pendiente: entra en la remesa siguiente. */
    @Transactional
    public CuotaEntidad reintentar(UUID id) {
        CuotaEntidad c = bloquear(id, Set.of(EstadoCuotaMensual.DEVUELTA));
        jdbc.sql("""
                UPDATE suscripcion_cuota SET estado = 'PENDIENTE', remesa_id = NULL, adeudo_id = NULL, motivo = NULL,
                       actualizado = now() WHERE id = :id""").param("id", id).update();
        auditar(c, "suscripcion_cuota.reintentar", Map.of());
        return porId(id);
    }

    /** La entidad pagó por transferencia una cuota pendiente o devuelta. */
    @Transactional
    public CuotaEntidad cobrar(UUID id, LocalDate fecha) {
        if (fecha.isAfter(SuscripcionService.hoy()) || fecha.isBefore(LocalDate.of(2020, 1, 1))) {
            throw ExcepcionNegocio.campoInvalido("fecha", "La fecha del cobro no puede ser futura.");
        }
        CuotaEntidad c = bloquear(id, Set.of(EstadoCuotaMensual.PENDIENTE, EstadoCuotaMensual.DEVUELTA));
        jdbc.sql("""
                UPDATE suscripcion_cuota SET estado = 'COBRADA', medio_cobro = 'TRANSFERENCIA', fecha_cobro = :f,
                       remesa_id = NULL, adeudo_id = NULL, motivo = NULL, actualizado = now() WHERE id = :id""")
                .param("f", fecha).param("id", id).update();
        auditar(c, "suscripcion_cuota.cobrar", Map.of("fecha", fecha.toString()));
        return porId(id);
    }

    /** No se cobra esa cuota (se queda anulada y el mes no se vuelve a generar). */
    @Transactional
    public CuotaEntidad anular(UUID id, String motivo) {
        CuotaEntidad c = bloquear(id, Set.of(EstadoCuotaMensual.PENDIENTE, EstadoCuotaMensual.DEVUELTA));
        jdbc.sql("""
                UPDATE suscripcion_cuota SET estado = 'ANULADA', remesa_id = NULL, adeudo_id = NULL, motivo = :m,
                       actualizado = now() WHERE id = :id""").param("m", motivo.strip()).param("id", id).update();
        auditar(c, "suscripcion_cuota.anular", Map.of("motivo", motivo.strip()));
        return porId(id);
    }

    /** Domiciliación y últimas cuotas de la entidad activa de la sesión (nunca de otra). */
    public CobrosDeLaEntidad deLaEntidadActiva() {
        UUID entidadId = ContextoEntidad.entidadActivaObligatoria();
        AcreedorMananta acreedor = mandatos.acreedor();
        List<CuotaEntidad> cuotas = jdbc.sql(SELECT + " WHERE c.entidad_id = :e ORDER BY c.mes DESC LIMIT :l")
                .param("e", entidadId).param("l", CUOTAS_DE_LA_ENTIDAD).query(CuotasService::cuota).list();
        return new CobrosDeLaEntidad(mandatos.ultimo(entidadId).orElse(null), acreedor.nombre(),
                acreedor.identificador(), conNombres(cuotas));
    }

    // --- Auxiliares -------------------------------------------------------------------------------------------

    private static final String SELECT = """
            SELECT c.id, c.entidad_id, NULL AS entidad, c.mes, c.importe, c.plan_nombre, c.tramo, c.hermanos, c.estado,
                   r.referencia, c.medio_cobro, c.fecha_cobro, c.motivo
              FROM suscripcion_cuota c
              LEFT JOIN suscripcion_remesa r ON r.id = c.remesa_id""";

    private static CuotaEntidad cuota(ResultSet rs, int n) throws SQLException {
        return new CuotaEntidad(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                YearMonth.from(rs.getObject(4, LocalDate.class)), rs.getBigDecimal(5), rs.getString(6), rs.getInt(7),
                rs.getInt(8), EstadoCuotaMensual.valueOf(rs.getString(9)), rs.getString(10), rs.getString(11),
                rs.getObject(12, LocalDate.class), rs.getString(13));
    }

    private CuotaEntidad porId(UUID id) {
        return jdbc.sql(SELECT + " WHERE c.id = :id").param("id", id).query(CuotasService::cuota).optional()
                .map(c -> conNombres(List.of(c)).getFirst())
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    /** Pone el nombre de cada entidad (lo da el módulo entidad: aquí no se lee su tabla). */
    private List<CuotaEntidad> conNombres(List<CuotaEntidad> cuotas) {
        Map<UUID, String> nombres = new java.util.HashMap<>();
        entidades.buscar(cuotas.stream().map(CuotaEntidad::entidadId).collect(java.util.stream.Collectors.toSet()))
                .forEach(e -> nombres.put(e.id(), e.nombre()));
        return cuotas.stream().map(c -> new CuotaEntidad(c.id(), c.entidadId(), nombres.get(c.entidadId()), c.mes(),
                c.importe(), c.plan(), c.tramo(), c.hermanos(), c.estado(), c.remesaReferencia(), c.medioCobro(),
                c.fechaCobro(), c.motivo())).toList();
    }

    private CuotaEntidad bloquear(UUID id, Set<EstadoCuotaMensual> admitidos) {
        jdbc.sql("SELECT id FROM suscripcion_cuota WHERE id = :id FOR UPDATE").param("id", id).query(UUID.class)
                .optional().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        CuotaEntidad c = porId(id);
        if (!admitidos.contains(c.estado())) {
            throw new ExcepcionNegocio(CodigoError.CUOTA_NO_MODIFICABLE);
        }
        return c;
    }

    private void auditar(CuotaEntidad c, String accion, Map<String, ?> extra) {
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("mes", c.mes().toString());
        detalle.put("importe", c.importe().toPlainString());
        detalle.put("estadoAnterior", c.estado().name());
        detalle.putAll(extra);
        ContextoEntidad.ejecutarPara(c.entidadId(), () -> {
            auditor.registrar(accion, RECURSO, c.id(), detalle);
            return null;
        });
    }
}

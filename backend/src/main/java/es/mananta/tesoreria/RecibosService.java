package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.CuotasCensoService;
import es.mananta.censo.api.HermanoReferencia;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.tesoreria.api.CobroVista;
import es.mananta.tesoreria.api.DetalleRecibo;
import es.mananta.tesoreria.api.EstadoRecibo;
import es.mananta.tesoreria.api.MedioCobro;
import es.mananta.tesoreria.api.FormaPago;
import es.mananta.tesoreria.api.PaginaRecibos;
import es.mananta.tesoreria.api.ReciboVista;

/** Consulta de recibos de la entidad activa (S27, solo lectura). */
@Service
public class RecibosService {

    static final int TAMANO_PAGINA = 50;

    private final JdbcClient jdbc;
    private final ContactosCensoService referencias;
    private final CuotasCensoService censo;

    RecibosService(JdbcClient jdbc, ContactosCensoService referencias, CuotasCensoService censo) {
        this.jdbc = jdbc;
        this.referencias = referencias;
        this.censo = censo;
    }

    @Transactional(readOnly = true)
    public PaginaRecibos listar(Integer ejercicio, Integer mes, String texto, String tipo, UUID extraordinaria,
            String estado, int pagina) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (mes != null && (mes < 1 || mes > 12)) {
            throw new ExcepcionNegocio(CodigoError.PERIODO_NO_VALIDO);
        }
        if (pagina < 0) {
            throw new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
        }
        StringBuilder donde = new StringBuilder("entidad_id = :e");
        Map<String, Object> parametros = new HashMap<>();
        parametros.put("e", entidad);
        if (ejercicio != null) {
            donde.append(" AND ejercicio = :j");
            parametros.put("j", ejercicio);
        }
        if (mes != null) {
            donde.append(" AND mes_inicio = :m");
            parametros.put("m", mes);
        }
        if (tipo != null && !tipo.isBlank()) {
            if (!tipo.equals("ORDINARIA") && !tipo.equals("EXTRAORDINARIA") && !tipo.equals("GASTOS_DEVOLUCION")
                    && !tipo.equals("RESERVA")) {
                throw new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
            }
            donde.append(" AND tipo = :tipo");
            parametros.put("tipo", tipo);
        }
        if (estado != null && !estado.isBlank()) {
            try {
                EstadoRecibo.valueOf(estado);
            } catch (IllegalArgumentException e) {
                throw new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
            }
            donde.append(" AND estado = :estado");
            parametros.put("estado", estado);
        }
        if (extraordinaria != null) {
            donde.append(" AND cuota_extraordinaria_id = :x");
            parametros.put("x", extraordinaria);
        }
        String buscado = texto == null ? "" : texto.strip();
        if (buscado.length() > 100) {
            throw ExcepcionNegocio.campoInvalido("texto", "El texto que buscas es demasiado largo.");
        }
        if (!buscado.isEmpty()) {
            Set<UUID> ids = censo.idsPorTexto(buscado);
            donde.append(" AND (numero::text = :t OR (:ids_vacio = false AND (hermano_id IN (:ids) OR pagador_id IN (:ids))))");
            parametros.put("t", buscado.replaceAll("\\D", "").isEmpty() ? "-" : buscado.replaceAll("\\D", "")
                    .replaceFirst("^0+(?!$)", ""));
            parametros.put("ids_vacio", ids.isEmpty());
            parametros.put("ids", ids.isEmpty() ? List.of(new UUID(0, 0)) : ids);
        }
        JdbcClient.StatementSpec total = jdbc.sql("SELECT count(*), coalesce(sum(importe), 0) FROM recibo WHERE " + donde);
        parametros.forEach(total::param);
        Object[] cifras = total.query((rs, n) -> new Object[] { rs.getLong(1), rs.getBigDecimal(2) }).single();

        JdbcClient.StatementSpec datos = jdbc.sql(columnas() + " WHERE " + donde
                + " ORDER BY ejercicio, mes_inicio, numero LIMIT :limite OFFSET :desde");
        parametros.forEach(datos::param);
        datos.param("limite", TAMANO_PAGINA).param("desde", (long) pagina * TAMANO_PAGINA);
        List<Fila> filas = datos.query(RecibosService::fila).list();
        return new PaginaRecibos(vistas(filas), pagina, TAMANO_PAGINA, (Long) cifras[0], (BigDecimal) cifras[1]);
    }

    /** Recibos de un hermano (también de otros ejercicios), del más reciente al más antiguo. */
    @Transactional(readOnly = true)
    List<ReciboVista> deHermano(UUID hermanoId) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        List<Fila> filas = jdbc.sql(columnas() + " WHERE entidad_id = :e AND hermano_id = :h"
                + " ORDER BY ejercicio DESC, mes_inicio DESC, numero DESC LIMIT 200")
                .param("e", entidad).param("h", hermanoId).query(RecibosService::fila).list();
        return vistas(filas);
    }

    /** Un recibo de la entidad activa con sus cobros; {@code 404} si no existe o es de otra entidad. */
    @Transactional(readOnly = true)
    public DetalleRecibo detalle(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Fila fila = jdbc.sql(columnas() + " WHERE entidad_id = :e AND id = :id").param("e", entidad).param("id", id)
                .query(RecibosService::fila).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        List<CobroVista> cobros = jdbc.sql("""
                SELECT id, fecha, importe, medio, nota, creado, anulado, motivo_anulacion FROM cobro
                 WHERE entidad_id = :e AND recibo_id = :id ORDER BY creado, id""")
                .param("e", entidad).param("id", id)
                .query((rs, n) -> new CobroVista(rs.getObject("id", UUID.class), rs.getObject("fecha", java.time.LocalDate.class),
                        rs.getBigDecimal("importe"), MedioCobro.valueOf(rs.getString("medio")), rs.getString("nota"),
                        rs.getTimestamp("creado").toInstant(),
                        rs.getTimestamp("anulado") == null ? null : rs.getTimestamp("anulado").toInstant(),
                        rs.getString("motivo_anulacion")))
                .list();
        String motivo = jdbc.sql("SELECT motivo_anulacion FROM recibo WHERE entidad_id = :e AND id = :id")
                .param("e", entidad).param("id", id).query(String.class).optional().orElse(null);
        return new DetalleRecibo(vistas(List.of(fila)).get(0), cobros, motivo);
    }

    /** Recibos de los ids dados (de la entidad activa), en el orden del ejercicio y el número. */
    @Transactional(readOnly = true)
    List<ReciboVista> porIds(java.util.Collection<UUID> ids) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (ids.isEmpty()) {
            return List.of();
        }
        List<Fila> filas = jdbc.sql(columnas() + " WHERE entidad_id = :e AND id IN (:ids) ORDER BY ejercicio, numero")
                .param("e", entidad).param("ids", ids).query(RecibosService::fila).list();
        return vistas(filas);
    }

    /**
     * Recibos que la remesa SEPA (S30) puede incluir: pendientes, sin ningún cobro vigente y con forma de pago
     * domiciliada. Uno cobrado, cobrado en parte o anulado nunca entra.
     */
    @Transactional(readOnly = true)
    public List<ReciboVista> remesables() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return vistas(jdbc.sql(columnas() + " " + """
                WHERE entidad_id = :e AND estado = 'PENDIENTE' AND importe_cobrado = 0
                   AND forma_pago = 'DOMICILIACION'
                 ORDER BY fecha_inicio, ejercicio, numero""").param("e", entidad).query(RecibosService::fila).list());
    }

    static String columnas() {
        return """
                SELECT id, ejercicio, numero, hermano_id, pagador_id, concepto, importe, prorrateado, forma_pago,
                       estado, fecha_inicio, fecha_fin, tipo, importe_cobrado, version FROM recibo""";
    }

    private record Fila(UUID id, int ejercicio, int numero, UUID hermano, UUID pagador, String concepto,
            BigDecimal importe, boolean prorrateado, FormaPago formaPago, EstadoRecibo estado,
            java.time.LocalDate inicio, java.time.LocalDate fin, String tipo, BigDecimal cobrado, long version) {
    }

    private static Fila fila(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Fila(rs.getObject("id", UUID.class), rs.getInt("ejercicio"), rs.getInt("numero"),
                rs.getObject("hermano_id", UUID.class), rs.getObject("pagador_id", UUID.class),
                rs.getString("concepto"), rs.getBigDecimal("importe"), rs.getBoolean("prorrateado"),
                FormaPago.valueOf(rs.getString("forma_pago")), EstadoRecibo.valueOf(rs.getString("estado")),
                rs.getObject("fecha_inicio", java.time.LocalDate.class),
                rs.getObject("fecha_fin", java.time.LocalDate.class), rs.getString("tipo"),
                rs.getBigDecimal("importe_cobrado"), rs.getLong("version"));
    }

    private List<ReciboVista> vistas(List<Fila> filas) {
        Set<UUID> ids = new java.util.HashSet<>();
        filas.forEach(f -> {
            ids.add(f.hermano());
            ids.add(f.pagador());
        });
        Map<UUID, HermanoReferencia> porId = new HashMap<>();
        referencias.referencias(ids).forEach(r -> porId.put(r.id(), r));
        Map<UUID, String> motivos = motivosDevolucion(filas.stream()
                .filter(f -> f.estado() == EstadoRecibo.DEVUELTO).map(Fila::id).toList());
        List<ReciboVista> vistas = new ArrayList<>();
        for (Fila f : filas) {
            HermanoReferencia h = porId.get(f.hermano());
            HermanoReferencia p = porId.get(f.pagador());
            vistas.add(new ReciboVista(f.id(), f.ejercicio(), "%d/%06d".formatted(f.ejercicio(), f.numero()),
                    f.hermano(), h == null ? null : h.numero(), h == null ? null : nombre(h), f.pagador(),
                    p == null ? null : nombre(p), f.concepto(), f.importe(), f.prorrateado(), f.formaPago(),
                    f.estado(), f.inicio(), f.fin(), f.tipo(), f.cobrado(),
                    f.estado() == EstadoRecibo.ANULADO ? BigDecimal.ZERO : f.importe().subtract(f.cobrado()),
                    f.version(), motivos.get(f.id())));
        }
        return vistas;
    }

    /** Motivo del banco de la última devolución de cada recibo devuelto (S31). */
    private Map<UUID, String> motivosDevolucion(List<UUID> recibos) {
        Map<UUID, String> porRecibo = new HashMap<>();
        if (recibos.isEmpty()) {
            return porRecibo;
        }
        jdbc.sql("""
                SELECT DISTINCT ON (rr.recibo_id) rr.recibo_id, a.motivo_devolucion
                  FROM remesa_recibo rr JOIN remesa_adeudo a ON a.entidad_id = rr.entidad_id AND a.id = rr.adeudo_id
                 WHERE rr.entidad_id = :e AND rr.recibo_id IN (:ids) AND a.devuelto IS NOT NULL
                 ORDER BY rr.recibo_id, a.devuelto DESC""")
                .param("e", ContextoEntidad.entidadActivaObligatoria()).param("ids", recibos)
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), rs.getString(2)))
                .list().forEach(e -> porRecibo.put(e.getKey(), e.getValue()));
        return porRecibo;
    }

    private static String nombre(HermanoReferencia r) {
        return (r.nombre() + " " + r.apellido1()
                + (r.apellido2() == null || r.apellido2().isBlank() ? "" : " " + r.apellido2())).trim();
    }
}

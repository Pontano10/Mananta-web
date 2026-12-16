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
import es.mananta.tesoreria.api.EstadoRecibo;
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
            int pagina) {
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
            if (!tipo.equals("ORDINARIA") && !tipo.equals("EXTRAORDINARIA")) {
                throw new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
            }
            donde.append(" AND tipo = :tipo");
            parametros.put("tipo", tipo);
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

    private static String columnas() {
        return """
                SELECT id, ejercicio, numero, hermano_id, pagador_id, concepto, importe, prorrateado, forma_pago,
                       estado, fecha_inicio, fecha_fin, tipo FROM recibo""";
    }

    private record Fila(UUID id, int ejercicio, int numero, UUID hermano, UUID pagador, String concepto,
            BigDecimal importe, boolean prorrateado, FormaPago formaPago, EstadoRecibo estado,
            java.time.LocalDate inicio, java.time.LocalDate fin, String tipo) {
    }

    private static Fila fila(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Fila(rs.getObject("id", UUID.class), rs.getInt("ejercicio"), rs.getInt("numero"),
                rs.getObject("hermano_id", UUID.class), rs.getObject("pagador_id", UUID.class),
                rs.getString("concepto"), rs.getBigDecimal("importe"), rs.getBoolean("prorrateado"),
                FormaPago.valueOf(rs.getString("forma_pago")), EstadoRecibo.valueOf(rs.getString("estado")),
                rs.getObject("fecha_inicio", java.time.LocalDate.class),
                rs.getObject("fecha_fin", java.time.LocalDate.class), rs.getString("tipo"));
    }

    private List<ReciboVista> vistas(List<Fila> filas) {
        Set<UUID> ids = new java.util.HashSet<>();
        filas.forEach(f -> {
            ids.add(f.hermano());
            ids.add(f.pagador());
        });
        Map<UUID, HermanoReferencia> porId = new HashMap<>();
        referencias.referencias(ids).forEach(r -> porId.put(r.id(), r));
        List<ReciboVista> vistas = new ArrayList<>();
        for (Fila f : filas) {
            HermanoReferencia h = porId.get(f.hermano());
            HermanoReferencia p = porId.get(f.pagador());
            vistas.add(new ReciboVista(f.id(), f.ejercicio(), "%d/%06d".formatted(f.ejercicio(), f.numero()),
                    f.hermano(), h == null ? null : h.numero(), h == null ? null : nombre(h), f.pagador(),
                    p == null ? null : nombre(p), f.concepto(), f.importe(), f.prorrateado(), f.formaPago(),
                    f.estado(), f.inicio(), f.fin(), f.tipo()));
        }
        return vistas;
    }

    private static String nombre(HermanoReferencia r) {
        return (r.nombre() + " " + r.apellido1()
                + (r.apellido2() == null || r.apellido2().isBlank() ? "" : " " + r.apellido2())).trim();
    }
}

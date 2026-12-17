package es.mananta.tesoreria;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.api.HermanoReferencia;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.LimitadorPeticiones;
import es.mananta.tesoreria.api.FilaMorosidad;
import es.mananta.tesoreria.api.PaginaMorosidad;
import es.mananta.tesoreria.api.ReciboVista;

/**
 * Pendientes y morosidad por pagador (S29). Un recibo está vencido cuando su fecha de inicio (la de cargo en los
 * extraordinarios) es igual o anterior a la fecha pedida, y sigue pendiente o cobrado en parte.
 */
@Service
public class MorosidadService {

    static final int TAMANO_PAGINA = 50;
    static final int MAX_EXCEL = 5000;
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final String VENCIDOS = """
            entidad_id = :e AND estado IN ('PENDIENTE', 'PARCIAL', 'DEVUELTO') AND fecha_inicio <= :h
            AND (CAST(:j AS integer) IS NULL OR ejercicio = CAST(:j AS integer))""";

    private final JdbcClient jdbc;
    private final ContactosCensoService referencias;
    private final RecibosService recibos;
    private final CuotaService cuotas;
    private final LimitadorPeticiones limitador;
    private final Auditor auditor;

    MorosidadService(JdbcClient jdbc, ContactosCensoService referencias, RecibosService recibos, CuotaService cuotas,
            LimitadorPeticiones limitador, Auditor auditor) {
        this.jdbc = jdbc;
        this.referencias = referencias;
        this.recibos = recibos;
        this.cuotas = cuotas;
        this.limitador = limitador;
        this.auditor = auditor;
    }

    @Transactional(readOnly = true)
    public PaginaMorosidad listar(Integer ejercicio, LocalDate hasta, int pagina) {
        if (pagina < 0) {
            throw new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
        }
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Integer j = ejercicio == null ? null : cuotas.ejercicioValido(ejercicio);
        LocalDate fecha = hasta == null ? LocalDate.now(MADRID) : hasta;
        Object[] cifras = jdbc.sql("""
                SELECT count(*), coalesce(sum(p), 0) FROM (
                  SELECT sum(importe - importe_cobrado) p FROM recibo WHERE""" + " " + VENCIDOS + """
                   GROUP BY pagador_id) x""")
                .param("e", entidad).param("h", fecha).param("j", j)
                .query((rs, n) -> new Object[] { rs.getLong(1), rs.getBigDecimal(2) }).single();
        List<FilaMorosidad> filas = filas(entidad, j, fecha, TAMANO_PAGINA, (long) pagina * TAMANO_PAGINA);
        return new PaginaMorosidad(filas, pagina, TAMANO_PAGINA, (Long) cifras[0], (BigDecimal) cifras[1], fecha);
    }

    /** Recibos vencidos y sin cobrar de un pagador. */
    @Transactional(readOnly = true)
    public List<ReciboVista> deUnPagador(UUID pagadorId, Integer ejercicio, LocalDate hasta) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Integer j = ejercicio == null ? null : cuotas.ejercicioValido(ejercicio);
        LocalDate fecha = hasta == null ? LocalDate.now(MADRID) : hasta;
        List<UUID> ids = jdbc.sql("SELECT id FROM recibo WHERE " + VENCIDOS + " AND pagador_id = :p LIMIT 500")
                .param("e", entidad).param("h", fecha).param("j", j).param("p", pagadorId).query(UUID.class).list();
        if (ids.isEmpty() && referencias.referencias(Set.of(pagadorId)).isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        return recibos.porIds(ids);
    }

    @Transactional
    public byte[] excel(Integer ejercicio, LocalDate hasta) {
        UUID usuario = ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
        if (!limitador.permitir("morosidad-excel:" + usuario, ReciboPdfService.DESCARGAS_POR_MINUTO)) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Integer j = ejercicio == null ? null : cuotas.ejercicioValido(ejercicio);
        LocalDate fecha = hasta == null ? LocalDate.now(MADRID) : hasta;
        List<FilaMorosidad> filas = filas(entidad, j, fecha, MAX_EXCEL, 0);
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try {
            Workbook libro = new Workbook(salida, "Mananta", "1.0");
            Worksheet hoja = libro.newWorksheet(TextosTesoreria.texto("morosidad.hoja"));
            String[] titulos = { "morosidad.numero", "morosidad.pagador", "morosidad.recibos", "morosidad.pendiente",
                    "morosidad.masAntiguo" };
            for (int c = 0; c < titulos.length; c++) {
                String titulo = TextosTesoreria.texto(titulos[c]);
                hoja.value(0, c, titulo);
                hoja.style(0, c).bold().fillColor("DDEBF7").set();
                hoja.width(c, Math.max(12, Math.min(40, titulo.length() + 4)));
            }
            hoja.width(1, 36);
            hoja.freezePane(0, 1);
            int fila = 1;
            for (FilaMorosidad f : filas) {
                if (f.pagadorNumero() != null) {
                    hoja.value(fila, 0, f.pagadorNumero());
                }
                hoja.value(fila, 1, f.pagadorNombre());
                hoja.value(fila, 2, f.recibos());
                hoja.value(fila, 3, f.pendiente());
                hoja.style(fila, 3).format("#,##0.00").set();
                hoja.value(fila, 4, f.masAntiguo());
                hoja.style(fila, 4).format("dd/mm/yyyy").set();
                fila++;
            }
            libro.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        auditor.registrar("morosidad.exportar", "recibo", null, Map.of("pagadores", filas.size()));
        return salida.toByteArray();
    }

    static String nombreExcel(LocalDate hasta) {
        return TextosTesoreria.texto("morosidad.nombre", (hasta == null ? LocalDate.now(MADRID) : hasta).toString());
    }

    private List<FilaMorosidad> filas(UUID entidad, Integer ejercicio, LocalDate fecha, int limite, long desde) {
        record Bruta(UUID pagador, long recibos, BigDecimal pendiente, LocalDate masAntiguo) {
        }
        List<Bruta> brutas = jdbc.sql("""
                SELECT pagador_id, count(*) n, sum(importe - importe_cobrado) p, min(fecha_inicio) m
                  FROM recibo WHERE""" + " " + VENCIDOS + """
                 GROUP BY pagador_id ORDER BY p DESC, m, pagador_id LIMIT :l OFFSET :d""")
                .param("e", entidad).param("h", fecha).param("j", ejercicio).param("l", limite).param("d", desde)
                .query((rs, n) -> new Bruta(rs.getObject(1, UUID.class), rs.getLong(2), rs.getBigDecimal(3),
                        rs.getObject(4, LocalDate.class)))
                .list();
        Map<UUID, HermanoReferencia> porId = new HashMap<>();
        referencias.referencias(brutas.stream().map(Bruta::pagador).toList()).forEach(r -> porId.put(r.id(), r));
        return brutas.stream().map(b -> {
            HermanoReferencia p = porId.get(b.pagador());
            String nombre = p == null ? null : (p.nombre() + " " + p.apellido1()
                    + (p.apellido2() == null || p.apellido2().isBlank() ? "" : " " + p.apellido2())).trim();
            return new FilaMorosidad(b.pagador(), p == null ? null : p.numero(), nombre, b.recibos(), b.pendiente(),
                    b.masAntiguo());
        }).toList();
    }
}

package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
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
import es.mananta.censo.api.HermanoReferencia;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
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
    /** Deuda por antigüedad desde el vencimiento: hasta 30 días, 31–90, 91–365 y más de un año. */
    private static final String TRAMOS = """
            COALESCE(SUM(importe - importe_cobrado) FILTER (WHERE CAST(:h AS date) - fecha_inicio <= 30), 0),
            COALESCE(SUM(importe - importe_cobrado) FILTER (WHERE CAST(:h AS date) - fecha_inicio BETWEEN 31 AND 90), 0),
            COALESCE(SUM(importe - importe_cobrado) FILTER (WHERE CAST(:h AS date) - fecha_inicio BETWEEN 91 AND 365), 0),
            COALESCE(SUM(importe - importe_cobrado) FILTER (WHERE CAST(:h AS date) - fecha_inicio > 365), 0)""";

    private final JdbcClient jdbc;
    private final ContactosCensoService referencias;
    private final RecibosService recibos;
    private final CuotaService cuotas;
    private final InformesTesoreriaService informes;
    private final Auditor auditor;

    MorosidadService(JdbcClient jdbc, ContactosCensoService referencias, RecibosService recibos, CuotaService cuotas,
            InformesTesoreriaService informes, Auditor auditor) {
        this.jdbc = jdbc;
        this.referencias = referencias;
        this.recibos = recibos;
        this.cuotas = cuotas;
        this.informes = informes;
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
        Object[] cifras = jdbc.sql("SELECT count(DISTINCT pagador_id), COALESCE(SUM(importe - importe_cobrado), 0), "
                + TRAMOS + " FROM recibo WHERE " + VENCIDOS)
                .param("e", entidad).param("h", fecha).param("j", j)
                .query((rs, n) -> new Object[] { rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3),
                        rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBigDecimal(6) })
                .single();
        List<FilaMorosidad> filas = filas(entidad, j, fecha, TAMANO_PAGINA, (long) pagina * TAMANO_PAGINA);
        return new PaginaMorosidad(filas, pagina, TAMANO_PAGINA, (Long) cifras[0], (BigDecimal) cifras[1], fecha,
                (BigDecimal) cifras[2], (BigDecimal) cifras[3], (BigDecimal) cifras[4], (BigDecimal) cifras[5]);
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

    /** Morosidad en Excel (S29) con los tramos de antigüedad (S35). Límite de descargas de informes y auditada. */
    @Transactional
    public byte[] excel(Integer ejercicio, LocalDate hasta) {
        return exportar(ejercicio, hasta, InformesTesoreriaService.Formato.EXCEL).contenido();
    }

    /** Morosidad en PDF (S35), con el membrete de la entidad. */
    @Transactional
    public InformesTesoreriaService.Descarga pdf(Integer ejercicio, LocalDate hasta) {
        return exportar(ejercicio, hasta, InformesTesoreriaService.Formato.PDF);
    }

    private InformesTesoreriaService.Descarga exportar(Integer ejercicio, LocalDate hasta,
            InformesTesoreriaService.Formato formato) {
        informes.limitar();
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Integer j = ejercicio == null ? null : cuotas.ejercicioValido(ejercicio);
        LocalDate fecha = hasta == null ? LocalDate.now(MADRID) : hasta;
        PaginaMorosidad cifras = listar(j, fecha, 0);
        if (cifras.total() > MAX_EXCEL) {
            // Sin cortar el detalle: la fila de total tiene que cuadrar con lo que se descarga.
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_FILAS,
                    "Hay demasiados pagadores con deuda para un solo informe (máximo " + MAX_EXCEL + ").");
        }
        List<FilaMorosidad> filas = filas(entidad, j, fecha, MAX_EXCEL, 0);
        List<ExportadorInformes.Fila> datos = new ArrayList<>();
        for (FilaMorosidad f : filas) {
            datos.add(ExportadorInformes.Fila.de(f.pagadorNumero(), f.pagadorNombre(), f.recibos(), f.masAntiguo(),
                    f.hasta30(), f.hasta90(), f.hasta365(), f.masDeUnAnio(), f.pendiente()));
        }
        datos.add(ExportadorInformes.Fila.total(null, TextosTesoreria.texto("informe.total"), null, null,
                cifras.hasta30(), cifras.hasta90(), cifras.hasta365(), cifras.masDeUnAnio(), cifras.totalPendiente()));
        List<ExportadorInformes.Columna> columnas = List.of(
                new ExportadorInformes.Columna(TextosTesoreria.texto("morosidad.numero"), 1f, true),
                new ExportadorInformes.Columna(TextosTesoreria.texto("morosidad.pagador"), 6f, false),
                new ExportadorInformes.Columna(TextosTesoreria.texto("morosidad.recibos"), 1.4f, true),
                new ExportadorInformes.Columna(TextosTesoreria.texto("morosidad.masAntiguo"), 2f, false),
                new ExportadorInformes.Columna(TextosTesoreria.texto("morosidad.tramo30"), 1.6f, true),
                new ExportadorInformes.Columna(TextosTesoreria.texto("morosidad.tramo90"), 1.6f, true),
                new ExportadorInformes.Columna(TextosTesoreria.texto("morosidad.tramo365"), 1.6f, true),
                new ExportadorInformes.Columna(TextosTesoreria.texto("morosidad.tramoMas"), 1.6f, true),
                new ExportadorInformes.Columna(TextosTesoreria.texto("morosidad.pendiente"), 1.8f, true));
        ExportadorInformes.Tabla tabla = new ExportadorInformes.Tabla(null, TextosTesoreria.texto("morosidad.hoja"),
                columnas, datos, TextosTesoreria.texto("morosidad.vacia"));
        String detalle = TextosTesoreria.texto("morosidad.detalle", TextosTesoreria.fecha(fecha), cifras.total())
                + (j == null ? "" : " · " + TextosTesoreria.texto("morosidad.detalle.ejercicio", String.valueOf(j)));
        InformesTesoreriaService.Descarga d = informes.descargar(formato, "morosidad", j,
                TextosTesoreria.texto("morosidad.titulo"), detalle, false, List.of(tabla), true,
                TextosTesoreria.texto("morosidad.nombre.base", fecha.toString()));
        auditor.registrar("morosidad.exportar", "recibo", null, Map.of("pagadores", filas.size(), "formato",
                formato.name()));
        return d;
    }

    static String nombreExcel(LocalDate hasta) {
        return TextosTesoreria.texto("morosidad.nombre", (hasta == null ? LocalDate.now(MADRID) : hasta).toString());
    }

    private List<FilaMorosidad> filas(UUID entidad, Integer ejercicio, LocalDate fecha, int limite, long desde) {
        record Bruta(UUID pagador, long recibos, BigDecimal pendiente, LocalDate masAntiguo, BigDecimal t30,
                BigDecimal t90, BigDecimal t365, BigDecimal mas) {
        }
        List<Bruta> brutas = jdbc.sql("SELECT pagador_id, count(*) n, sum(importe - importe_cobrado) p, "
                + "min(fecha_inicio) m, " + TRAMOS + " FROM recibo WHERE " + VENCIDOS
                + " GROUP BY pagador_id ORDER BY p DESC, m, pagador_id LIMIT :l OFFSET :d")
                .param("e", entidad).param("h", fecha).param("j", ejercicio).param("l", limite).param("d", desde)
                .query((rs, n) -> new Bruta(rs.getObject(1, UUID.class), rs.getLong(2), rs.getBigDecimal(3),
                        rs.getObject(4, LocalDate.class), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7),
                        rs.getBigDecimal(8)))
                .list();
        Map<UUID, HermanoReferencia> porId = new HashMap<>();
        referencias.referencias(brutas.stream().map(Bruta::pagador).toList()).forEach(r -> porId.put(r.id(), r));
        return brutas.stream().map(b -> {
            HermanoReferencia p = porId.get(b.pagador());
            String nombre = p == null ? null : (p.nombre() + " " + p.apellido1()
                    + (p.apellido2() == null || p.apellido2().isBlank() ? "" : " " + p.apellido2())).trim();
            return new FilaMorosidad(b.pagador(), p == null ? null : p.numero(), nombre, b.recibos(), b.pendiente(),
                    b.masAntiguo(), b.t30(), b.t90(), b.t365(), b.mas());
        }).toList();
    }
}

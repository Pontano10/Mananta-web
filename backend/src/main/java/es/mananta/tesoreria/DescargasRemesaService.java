package es.mananta.tesoreria;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.pdf.TablaPdf;
import es.mananta.comun.seguridad.LimitadorPeticiones;

/**
 * Descargas de una remesa (S30): el fichero pain.008 y la relación de cargos (Excel o PDF) para darlos de alta a mano
 * en el banco. Todas llevan IBAN completos: se limitan a 20 por minuto y persona y quedan auditadas.
 */
@Service
public class DescargasRemesaService {

    static final int DESCARGAS_POR_MINUTO = 20;

    /** Formato de la relación de cargos. */
    public enum Formato {
        XLSX, PDF
    }

    private final RemesasService remesas;
    private final LimitadorPeticiones limitador;
    private final Auditor auditor;

    DescargasRemesaService(RemesasService remesas, LimitadorPeticiones limitador, Auditor auditor) {
        this.remesas = remesas;
        this.limitador = limitador;
        this.auditor = auditor;
    }

    @Transactional
    public RemesasService.Descarga xml(UUID id) {
        limitar();
        RemesasService.Descarga d = remesas.xml(id);
        remesas.anotarDescarga(id);
        auditor.registrar("remesa.descargar", "remesa", id, Map.of("referencia", d.referencia(), "formato", "XML"));
        return d;
    }

    @Transactional
    public RemesasService.Descarga relacion(UUID id, Formato formato) {
        limitar();
        RemesasService.Relacion r = remesas.relacion(id);
        remesas.anotarDescarga(id);
        byte[] contenido = formato == Formato.PDF ? pdf(r) : excel(r);
        auditor.registrar("remesa.descargar", "remesa", id, Map.of("referencia", r.referencia(), "formato",
                formato.name()));
        String clave = formato == Formato.PDF ? "remesa.relacion.nombre.pdf" : "remesa.relacion.nombre.xlsx";
        return new RemesasService.Descarga(contenido, TextosTesoreria.texto(clave, r.referencia()), r.referencia());
    }

    static byte[] excel(RemesasService.Relacion r) {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try {
            Workbook libro = new Workbook(salida, "Mananta", "1.0");
            Worksheet hoja = libro.newWorksheet(TextosTesoreria.texto("remesa.relacion.hoja"));
            String[] titulos = { "numero", "titular", "iban", "importe", "mandato", "firma", "secuencia", "concepto" };
            int[] anchos = { 6, 36, 32, 14, 26, 14, 11, 60 };
            for (int c = 0; c < titulos.length; c++) {
                hoja.value(0, c, TextosTesoreria.texto("remesa.relacion." + titulos[c]));
                hoja.style(0, c).bold().fillColor("DDEBF7").set();
                hoja.width(c, anchos[c]);
            }
            hoja.freezePane(0, 1);
            int fila = 1;
            for (RemesasService.CargoRelacion c : r.cargos()) {
                hoja.value(fila, 0, c.orden());
                hoja.value(fila, 1, c.titular());
                hoja.value(fila, 2, ibanAgrupado(c.iban()));
                hoja.value(fila, 3, c.importe());
                hoja.style(fila, 3).format("#,##0.00").set();
                hoja.value(fila, 4, c.mandato());
                hoja.value(fila, 5, c.firma());
                hoja.style(fila, 5).format("dd/mm/yyyy").set();
                hoja.value(fila, 6, c.secuencia().name());
                hoja.value(fila, 7, c.concepto());
                fila++;
            }
            hoja.value(fila, 1, TextosTesoreria.texto("remesa.relacion.total"));
            hoja.style(fila, 1).bold().set();
            hoja.value(fila, 3, r.total());
            hoja.style(fila, 3).bold().format("#,##0.00").set();
            libro.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return salida.toByteArray();
    }

    static byte[] pdf(RemesasService.Relacion r) {
        List<TablaPdf.Columna> columnas = List.of(
                new TablaPdf.Columna(TextosTesoreria.texto("remesa.relacion.numero"), 0.5f),
                new TablaPdf.Columna(TextosTesoreria.texto("remesa.relacion.titular"), 3f),
                new TablaPdf.Columna(TextosTesoreria.texto("remesa.relacion.iban"), 3.3f),
                new TablaPdf.Columna(TextosTesoreria.texto("remesa.relacion.importe"), 1.3f),
                new TablaPdf.Columna(TextosTesoreria.texto("remesa.relacion.mandato"), 2.2f),
                new TablaPdf.Columna(TextosTesoreria.texto("remesa.relacion.firma"), 1.2f),
                new TablaPdf.Columna(TextosTesoreria.texto("remesa.relacion.secuencia"), 1f),
                new TablaPdf.Columna(TextosTesoreria.texto("remesa.relacion.concepto"), 4f));
        List<List<String>> filas = new ArrayList<>();
        for (RemesasService.CargoRelacion c : r.cargos()) {
            filas.add(List.of(Integer.toString(c.orden()), c.titular(), ibanAgrupado(c.iban()),
                    TextosTesoreria.importe(c.importe()), c.mandato(), TextosTesoreria.fecha(c.firma()),
                    c.secuencia().name(), c.concepto()));
        }
        filas.add(java.util.Arrays.asList(null, TextosTesoreria.texto("remesa.relacion.total"), null,
                TextosTesoreria.importe(r.total()), null, null, null, null));
        String detalle = TextosTesoreria.texto("remesa.relacion.detalle", TextosTesoreria.fecha(r.fechaCobro()),
                r.cargos().size(), TextosTesoreria.importe(r.total()));
        return TablaPdf.generar(new TablaPdf.Cabecera(r.acreedor(),
                TextosTesoreria.texto("remesa.relacion.titulo", r.referencia()), detalle,
                TextosTesoreria.texto("remesa.relacion.pie")), columnas, filas, true);
    }

    /** «ES91 2100 0418 4502 0005 1332», más fácil de teclear en el banco. */
    static String ibanAgrupado(String iban) {
        String limpio = RemesasService.normalizarIban(iban);
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < limpio.length(); i += 4) {
            s.append(i == 0 ? "" : " ").append(limpio, i, Math.min(i + 4, limpio.length()));
        }
        return s.toString();
    }

    private void limitar() {
        UUID usuario = ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
        if (!limitador.permitir("remesa-descarga:" + usuario, DESCARGAS_POR_MINUTO)) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
    }
}

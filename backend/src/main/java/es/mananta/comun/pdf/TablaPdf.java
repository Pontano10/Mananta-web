package es.mananta.comun.pdf;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageContentStream.AppendMode;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;

/**
 * Listado en tabla en A4 (S19): cabecera con la entidad, el título y una línea de detalle (fecha y
 * filtros); encabezado de columnas repetido en cada página; celdas que pasan de línea si no caben; pie con
 * «Página X de Y».
 */
public final class TablaPdf {

    /** Una columna: título y peso relativo de su ancho. */
    public record Columna(String titulo, float peso) {
    }

    /** Lo que va encima de la tabla y el texto del pie ({@code %d} para la página y el total). */
    public record Cabecera(String entidad, String titulo, String detalle, String formatoPie) {
    }

    private static final float MARGEN = 15 * TextoPdf.MM;
    private static final float TAMANO = 9f;
    private static final float INTERLINEA = 11f;
    private static final float RELLENO = 3f;
    private static final int LINEAS_POR_CELDA = 4;

    private final PDDocument documento = new PDDocument();
    private final PDRectangle formato;
    private final List<Columna> columnas;
    private final float[] anchos;
    private PDPageContentStream lienzo;
    private float y;

    private TablaPdf(List<Columna> columnas, boolean apaisado) {
        this.formato = apaisado ? new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth()) : PDRectangle.A4;
        this.columnas = columnas;
        float total = columnas.stream().map(Columna::peso).reduce(0f, Float::sum);
        float disponible = formato.getWidth() - 2 * MARGEN;
        this.anchos = new float[columnas.size()];
        for (int i = 0; i < anchos.length; i++) {
            anchos[i] = disponible * columnas.get(i).peso() / total;
        }
    }

    /** Genera el PDF. Las filas traen un texto por columna ({@code null} = vacía). */
    public static byte[] generar(Cabecera cabecera, List<Columna> columnas, List<List<String>> filas, boolean apaisado) {
        if (columnas.isEmpty()) {
            throw new IllegalArgumentException("El listado necesita al menos una columna");
        }
        TablaPdf tabla = new TablaPdf(columnas, apaisado);
        try (PDDocument doc = tabla.documento) {
            doc.getDocumentInformation().setTitle(TextoPdf.limpio(cabecera.titulo(), TextoPdf.NORMAL));
            doc.getDocumentInformation().setProducer("Mananta");
            tabla.escribir(cabecera, filas);
            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            doc.save(salida);
            return salida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void escribir(Cabecera cabecera, List<List<String>> filas) throws IOException {
        nuevaPagina();
        float ancho = formato.getWidth() - 2 * MARGEN;
        texto(TextoPdf.lineas(TextoPdf.limpio(cabecera.entidad(), TextoPdf.NEGRITA), TextoPdf.NEGRITA, 14, ancho, 2),
                TextoPdf.NEGRITA, 14, 17);
        texto(TextoPdf.lineas(TextoPdf.limpio(cabecera.titulo(), TextoPdf.NEGRITA), TextoPdf.NEGRITA, 12, ancho, 2),
                TextoPdf.NEGRITA, 12, 15);
        texto(TextoPdf.lineas(TextoPdf.limpio(cabecera.detalle(), TextoPdf.NORMAL), TextoPdf.NORMAL, 9, ancho, 4),
                TextoPdf.NORMAL, 9, 11);
        y -= 6;
        encabezado();
        boolean par = false;
        for (List<String> fila : filas) {
            List<List<String>> celdas = new ArrayList<>();
            int alto = 1;
            for (int i = 0; i < anchos.length; i++) {
                String valor = i < fila.size() ? fila.get(i) : null;
                List<String> lineas = TextoPdf.lineas(TextoPdf.limpio(valor, TextoPdf.NORMAL), TextoPdf.NORMAL, TAMANO,
                        anchos[i] - 2 * RELLENO, LINEAS_POR_CELDA);
                celdas.add(lineas);
                alto = Math.max(alto, lineas.size());
            }
            float altoFila = alto * INTERLINEA + 2 * RELLENO;
            if (y - altoFila < MARGEN + 14) {
                nuevaPagina();
                encabezado();
                par = false;
            }
            if (par) {
                lienzo.setNonStrokingColor(0.94f, 0.94f, 0.94f);
                lienzo.addRect(MARGEN, y - altoFila, formato.getWidth() - 2 * MARGEN, altoFila);
                lienzo.fill();
                lienzo.setNonStrokingColor(0f, 0f, 0f);
            }
            celdas(celdas, TextoPdf.NORMAL);
            y -= altoFila;
            par = !par;
        }
        lienzo.close();
        pies(cabecera.formatoPie());
    }

    private void encabezado() throws IOException {
        List<List<String>> titulos = new ArrayList<>();
        int alto = 1;
        for (int i = 0; i < anchos.length; i++) {
            List<String> lineas = TextoPdf.lineas(TextoPdf.limpio(columnas.get(i).titulo(), TextoPdf.NEGRITA),
                    TextoPdf.NEGRITA, TAMANO, anchos[i] - 2 * RELLENO, 2);
            titulos.add(lineas);
            alto = Math.max(alto, lineas.size());
        }
        float altoFila = alto * INTERLINEA + 2 * RELLENO;
        celdas(titulos, TextoPdf.NEGRITA);
        y -= altoFila;
        lienzo.setLineWidth(0.8f);
        lienzo.moveTo(MARGEN, y);
        lienzo.lineTo(formato.getWidth() - MARGEN, y);
        lienzo.stroke();
    }

    private void celdas(List<List<String>> celdas, PDFont fuente) throws IOException {
        float x = MARGEN;
        for (int i = 0; i < celdas.size(); i++) {
            float linea = y - RELLENO - TAMANO;
            for (String texto : celdas.get(i)) {
                escribirEn(texto, fuente, TAMANO, x + RELLENO, linea);
                linea -= INTERLINEA;
            }
            x += anchos[i];
        }
    }

    private void texto(List<String> lineas, PDFont fuente, float tamano, float interlinea) throws IOException {
        for (String linea : lineas) {
            y -= interlinea;
            escribirEn(linea, fuente, tamano, MARGEN, y);
        }
    }

    private void escribirEn(String texto, PDFont fuente, float tamano, float x, float base) throws IOException {
        if (texto.isEmpty()) {
            return;
        }
        lienzo.beginText();
        lienzo.setFont(fuente, tamano);
        lienzo.newLineAtOffset(x, base);
        lienzo.showText(texto);
        lienzo.endText();
    }

    private void nuevaPagina() throws IOException {
        if (lienzo != null) {
            lienzo.close();
        }
        PDPage pagina = new PDPage(formato);
        documento.addPage(pagina);
        lienzo = new PDPageContentStream(documento, pagina);
        y = formato.getHeight() - MARGEN;
    }

    private void pies(String formatoPie) throws IOException {
        int total = documento.getNumberOfPages();
        for (int i = 0; i < total; i++) {
            PDPage pagina = documento.getPage(i);
            try (PDPageContentStream pie = new PDPageContentStream(documento, pagina, AppendMode.APPEND, true, true)) {
                String texto = TextoPdf.limpio(String.format(formatoPie, i + 1, total), TextoPdf.NORMAL);
                float ancho = TextoPdf.ancho(texto, TextoPdf.NORMAL, 8);
                pie.beginText();
                pie.setFont(TextoPdf.NORMAL, 8);
                pie.newLineAtOffset(formato.getWidth() - MARGEN - ancho, MARGEN / 2);
                pie.showText(texto);
                pie.endText();
            }
        }
    }
}

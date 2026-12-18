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
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/**
 * Informe en A4 con varias tablas (S35): membrete con el logotipo y el nombre de la entidad, título, una línea de
 * detalle, una marca opcional («Provisional») y una o varias tablas con su título. Las columnas numéricas se alinean a
 * la derecha y las filas destacadas (totales) van en negrita. Pie con «Página X de Y».
 */
public final class InformePdf {

    /** Una columna: título, peso relativo de su ancho y si es numérica (alineada a la derecha). */
    public record Columna(String titulo, float peso, boolean numerica) {
    }

    /** Una fila: un texto por columna ({@code null} = vacía); destacada = en negrita y con raya encima. */
    public record Fila(List<String> celdas, boolean destacada) {
        public static Fila de(String... celdas) {
            return new Fila(java.util.Arrays.asList(celdas), false);
        }

        public static Fila total(String... celdas) {
            return new Fila(java.util.Arrays.asList(celdas), true);
        }
    }

    /** Una tabla con su título (opcional) y un texto para cuando no tiene filas. */
    public record Tabla(String titulo, List<Columna> columnas, List<Fila> filas, String vacia) {
    }

    /** El informe completo; {@code formatoPie} lleva {@code %d} para la página y el total. */
    public record Informe(String entidad, byte[] logo, String titulo, String detalle, String marca, List<Tabla> tablas,
            String formatoPie, boolean apaisado) {
    }

    private static final float MARGEN = 15 * TextoPdf.MM;
    private static final float TAMANO = 9f;
    private static final float INTERLINEA = 11f;
    private static final float RELLENO = 3f;
    private static final int LINEAS_POR_CELDA = 3;

    private final PDDocument documento;
    private final PDRectangle formato;
    private PDPageContentStream lienzo;
    private float y;

    private InformePdf(PDDocument documento, boolean apaisado) {
        this.documento = documento;
        this.formato = apaisado ? new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth()) : PDRectangle.A4;
    }

    /** Genera el PDF del informe. */
    public static byte[] generar(Informe informe) {
        try (PDDocument doc = new PDDocument()) {
            doc.getDocumentInformation().setTitle(TextoPdf.limpio(informe.titulo(), TextoPdf.NORMAL));
            doc.getDocumentInformation().setProducer("Mananta");
            InformePdf pdf = new InformePdf(doc, informe.apaisado());
            pdf.escribir(informe);
            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            doc.save(salida);
            return salida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private float ancho() {
        return formato.getWidth() - 2 * MARGEN;
    }

    private void escribir(Informe informe) throws IOException {
        nuevaPagina();
        membrete(informe);
        for (Tabla tabla : informe.tablas()) {
            tabla(tabla);
        }
        lienzo.close();
        pies(informe.formatoPie());
    }

    private void membrete(Informe informe) throws IOException {
        float x = MARGEN;
        float alto = 14 * TextoPdf.MM;
        PDImageXObject logo = logo(informe.logo());
        if (logo != null) {
            float escala = Math.min(alto / logo.getHeight(), 35 * TextoPdf.MM / logo.getWidth());
            float w = logo.getWidth() * escala;
            float h = logo.getHeight() * escala;
            lienzo.drawImage(logo, MARGEN, y - h, w, h);
            x = MARGEN + w + 4 * TextoPdf.MM;
        }
        float disponible = formato.getWidth() - MARGEN - x;
        float base = y;
        for (String linea : TextoPdf.lineas(TextoPdf.limpio(informe.entidad(), TextoPdf.NEGRITA), TextoPdf.NEGRITA, 13,
                disponible, 2)) {
            base -= 16;
            escribirEn(linea, TextoPdf.NEGRITA, 13, x, base);
        }
        for (String linea : TextoPdf.lineas(TextoPdf.limpio(informe.titulo(), TextoPdf.NEGRITA), TextoPdf.NEGRITA, 12,
                disponible, 2)) {
            base -= 15;
            escribirEn(linea, TextoPdf.NEGRITA, 12, x, base);
        }
        for (String linea : TextoPdf.lineas(TextoPdf.limpio(informe.detalle(), TextoPdf.NORMAL), TextoPdf.NORMAL, 9,
                disponible, 3)) {
            base -= 11;
            escribirEn(linea, TextoPdf.NORMAL, 9, x, base);
        }
        if (informe.marca() != null && !informe.marca().isBlank()) {
            base -= 13;
            lienzo.setNonStrokingColor(0.6f, 0.1f, 0.1f);
            escribirEn(TextoPdf.limpio(informe.marca(), TextoPdf.NEGRITA), TextoPdf.NEGRITA, 10, x, base);
            lienzo.setNonStrokingColor(0f, 0f, 0f);
        }
        y = Math.min(base, logo == null ? base : y - alto) - 6;
        lienzo.setLineWidth(0.6f);
        linea(y);
        y -= 4;
    }

    private void tabla(Tabla tabla) throws IOException {
        float[] anchos = anchos(tabla.columnas());
        if (tabla.titulo() != null && !tabla.titulo().isBlank()) {
            sitio(INTERLINEA * 5);
            y -= 16;
            escribirEn(TextoPdf.limpio(tabla.titulo(), TextoPdf.NEGRITA), TextoPdf.NEGRITA, 11, MARGEN, y);
            y -= 4;
        }
        encabezado(tabla.columnas(), anchos);
        if (tabla.filas().isEmpty() && tabla.vacia() != null) {
            sitio(INTERLINEA + 2 * RELLENO);
            escribirEn(TextoPdf.limpio(tabla.vacia(), TextoPdf.NORMAL), TextoPdf.NORMAL, TAMANO, MARGEN + RELLENO,
                    y - RELLENO - TAMANO);
            y -= INTERLINEA + 2 * RELLENO;
        }
        boolean par = false;
        for (Fila fila : tabla.filas()) {
            PDFont fuente = fila.destacada() ? TextoPdf.NEGRITA : TextoPdf.NORMAL;
            List<List<String>> celdas = new ArrayList<>();
            int alto = 1;
            for (int i = 0; i < anchos.length; i++) {
                String valor = i < fila.celdas().size() ? fila.celdas().get(i) : null;
                List<String> lineas = TextoPdf.lineas(TextoPdf.limpio(valor, fuente), fuente, TAMANO,
                        anchos[i] - 2 * RELLENO, LINEAS_POR_CELDA);
                celdas.add(lineas);
                alto = Math.max(alto, lineas.size());
            }
            float altoFila = alto * INTERLINEA + 2 * RELLENO;
            if (y - altoFila < MARGEN + 14) {
                nuevaPagina();
                encabezado(tabla.columnas(), anchos);
                par = false;
            }
            if (par && !fila.destacada()) {
                lienzo.setNonStrokingColor(0.94f, 0.94f, 0.94f);
                lienzo.addRect(MARGEN, y - altoFila, ancho(), altoFila);
                lienzo.fill();
                lienzo.setNonStrokingColor(0f, 0f, 0f);
            }
            if (fila.destacada()) {
                lienzo.setLineWidth(0.5f);
                linea(y);
            }
            celdas(celdas, tabla.columnas(), anchos, fuente);
            y -= altoFila;
            par = !par;
        }
        y -= 6;
    }

    private float[] anchos(List<Columna> columnas) {
        if (columnas.isEmpty()) {
            throw new IllegalArgumentException("La tabla necesita al menos una columna");
        }
        float total = columnas.stream().map(Columna::peso).reduce(0f, Float::sum);
        float[] anchos = new float[columnas.size()];
        for (int i = 0; i < anchos.length; i++) {
            anchos[i] = ancho() * columnas.get(i).peso() / total;
        }
        return anchos;
    }

    private void encabezado(List<Columna> columnas, float[] anchos) throws IOException {
        List<List<String>> titulos = new ArrayList<>();
        int alto = 1;
        for (int i = 0; i < anchos.length; i++) {
            List<String> lineas = TextoPdf.lineas(TextoPdf.limpio(columnas.get(i).titulo(), TextoPdf.NEGRITA),
                    TextoPdf.NEGRITA, TAMANO, anchos[i] - 2 * RELLENO, 2);
            titulos.add(lineas);
            alto = Math.max(alto, lineas.size());
        }
        float altoFila = alto * INTERLINEA + 2 * RELLENO;
        sitio(altoFila + INTERLINEA + 2 * RELLENO);
        celdas(titulos, columnas, anchos, TextoPdf.NEGRITA);
        y -= altoFila;
        lienzo.setLineWidth(0.8f);
        linea(y);
    }

    private void celdas(List<List<String>> celdas, List<Columna> columnas, float[] anchos, PDFont fuente)
            throws IOException {
        float x = MARGEN;
        for (int i = 0; i < celdas.size(); i++) {
            float base = y - RELLENO - TAMANO;
            for (String texto : celdas.get(i)) {
                float posicion = columnas.get(i).numerica()
                        ? x + anchos[i] - RELLENO - TextoPdf.ancho(texto, fuente, TAMANO)
                        : x + RELLENO;
                escribirEn(texto, fuente, TAMANO, posicion, base);
                base -= INTERLINEA;
            }
            x += anchos[i];
        }
    }

    private void linea(float altura) throws IOException {
        lienzo.moveTo(MARGEN, altura);
        lienzo.lineTo(formato.getWidth() - MARGEN, altura);
        lienzo.stroke();
    }

    private void sitio(float necesario) throws IOException {
        if (y - necesario < MARGEN + 14) {
            nuevaPagina();
        }
    }

    private void escribirEn(String texto, PDFont fuente, float tamano, float x, float base) throws IOException {
        if (texto == null || texto.isEmpty()) {
            return;
        }
        lienzo.beginText();
        lienzo.setFont(fuente, tamano);
        lienzo.newLineAtOffset(x, base);
        lienzo.showText(texto);
        lienzo.endText();
    }

    private PDImageXObject logo(byte[] contenido) {
        if (contenido == null || contenido.length == 0) {
            return null;
        }
        try {
            return PDImageXObject.createFromByteArray(documento, contenido, "logotipo");
        } catch (IOException | RuntimeException e) {
            return null;
        }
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

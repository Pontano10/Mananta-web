package es.mananta.comun.pdf;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;

/**
 * Hojas A4 de 3 × 8 etiquetas de 70 × 37 mm (S19, D-S19-1), de izquierda a derecha y de arriba abajo. Se
 * puede empezar en cualquier posición de la primera hoja para aprovechar una hoja ya empezada. La
 * primera línea de cada etiqueta va en negrita.
 */
public final class EtiquetasPdf {

    public static final int COLUMNAS = 3;
    public static final int FILAS = 8;
    public static final int POR_HOJA = COLUMNAS * FILAS;

    private static final float ANCHO = 70 * TextoPdf.MM;
    private static final float ALTO = 37 * TextoPdf.MM;
    private static final float RELLENO = 5 * TextoPdf.MM;
    private static final float TAMANO = 9.5f;
    private static final float INTERLINEA = 11.5f;
    private static final int MAXIMO_LINEAS = 6;

    private EtiquetasPdf() {
    }

    /**
     * @param etiquetas líneas de cada etiqueta
     * @param inicio    posición de la primera etiqueta en la primera hoja, de 1 a 24
     */
    public static byte[] generar(String titulo, List<List<String>> etiquetas, int inicio) {
        if (inicio < 1 || inicio > POR_HOJA) {
            throw new IllegalArgumentException("Posición inicial fuera de la hoja");
        }
        PDRectangle a4 = PDRectangle.A4;
        float margenX = (a4.getWidth() - COLUMNAS * ANCHO) / 2;
        float margenY = (a4.getHeight() - FILAS * ALTO) / 2;
        try (PDDocument doc = new PDDocument()) {
            doc.getDocumentInformation().setTitle(TextoPdf.limpio(titulo, TextoPdf.NORMAL));
            doc.getDocumentInformation().setProducer("Mananta");
            PDPageContentStream lienzo = null;
            int posicion = inicio - 1;
            for (List<String> etiqueta : etiquetas) {
                if (lienzo == null || posicion == POR_HOJA) {
                    if (lienzo != null) {
                        lienzo.close();
                        posicion = 0;
                    }
                    PDPage pagina = new PDPage(a4);
                    doc.addPage(pagina);
                    lienzo = new PDPageContentStream(doc, pagina);
                }
                int fila = posicion / COLUMNAS;
                int columna = posicion % COLUMNAS;
                float x = margenX + columna * ANCHO + RELLENO;
                float arriba = a4.getHeight() - margenY - fila * ALTO - RELLENO;
                escribir(lienzo, etiqueta, x, arriba);
                posicion++;
            }
            if (lienzo == null) {
                doc.addPage(new PDPage(a4));
            } else {
                lienzo.close();
            }
            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            doc.save(salida);
            return salida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void escribir(PDPageContentStream lienzo, List<String> etiqueta, float x, float arriba)
            throws IOException {
        float anchoUtil = ANCHO - 2 * RELLENO;
        List<String> lineas = new ArrayList<>();
        List<PDFont> fuentes = new ArrayList<>();
        for (int i = 0; i < etiqueta.size() && lineas.size() < MAXIMO_LINEAS; i++) {
            PDFont fuente = i == 0 ? TextoPdf.NEGRITA : TextoPdf.NORMAL;
            String limpio = TextoPdf.limpio(etiqueta.get(i), fuente);
            for (String linea : TextoPdf.lineas(limpio, fuente, TAMANO, anchoUtil, 2)) {
                if (lineas.size() < MAXIMO_LINEAS) {
                    lineas.add(linea);
                    fuentes.add(fuente);
                }
            }
        }
        float base = arriba - TAMANO;
        for (int i = 0; i < lineas.size(); i++) {
            lienzo.beginText();
            lienzo.setFont(fuentes.get(i), TAMANO);
            lienzo.newLineAtOffset(x, base);
            lienzo.showText(lineas.get(i));
            lienzo.endText();
            base -= INTERLINEA;
        }
    }
}

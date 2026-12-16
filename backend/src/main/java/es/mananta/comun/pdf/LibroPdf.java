package es.mananta.comun.pdf;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.apache.pdfbox.pdmodel.PDDocument;

/**
 * Libro de PDF (S25): una portada con índice seguida de los documentos, en su orden. El índice dice en qué
 * página del libro empieza cada documento.
 */
public final class LibroPdf {

    /** Entrada del índice; el texto ya va traducido («Acta 3/2026 · 12/01/2026 · Junta ordinaria»). */
    public record Entrada(String texto, byte[] documento) {
    }

    private LibroPdf() {
    }

    /**
     * Genera el libro. {@code formatoEntrada} lleva un {@code %s} para el texto y un {@code %d} para la página.
     */
    public static byte[] generar(DocumentoPdf.Membrete membrete, String titulo, String detalle, String formatoEntrada,
            String formatoPagina, List<Entrada> entradas) {
        List<Integer> paginas = new ArrayList<>();
        for (Entrada entrada : entradas) {
            try (PDDocument doc = Loader.loadPDF(entrada.documento())) {
                paginas.add(doc.getNumberOfPages());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        // La portada puede ocupar varias páginas: se repite hasta que el número de páginas no cambia.
        int paginasPortada = 1;
        byte[] portada = null;
        for (int intento = 0; intento < 5; intento++) {
            portada = portada(membrete, titulo, detalle, formatoEntrada, formatoPagina, entradas, paginas,
                    paginasPortada);
            int reales = contar(portada);
            if (reales == paginasPortada) {
                break;
            }
            paginasPortada = reales;
        }
        try (PDDocument libro = Loader.loadPDF(portada)) {
            libro.getDocumentInformation().setTitle(TextoPdf.limpio(titulo, TextoPdf.NORMAL));
            libro.getDocumentInformation().setProducer("Mananta");
            PDFMergerUtility union = new PDFMergerUtility();
            for (Entrada entrada : entradas) {
                try (PDDocument doc = Loader.loadPDF(new RandomAccessReadBuffer(entrada.documento()))) {
                    union.appendDocument(libro, doc);
                }
            }
            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            libro.save(salida);
            return salida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] portada(DocumentoPdf.Membrete membrete, String titulo, String detalle, String formatoEntrada,
            String formatoPagina, List<Entrada> entradas, List<Integer> paginas, int paginasPortada) {
        List<DocumentoPdf.Bloque> bloques = new ArrayList<>();
        if (detalle != null && !detalle.isBlank()) {
            bloques.add(new DocumentoPdf.Texto(detalle));
        }
        List<String> indice = new ArrayList<>();
        int pagina = paginasPortada + 1;
        for (int i = 0; i < entradas.size(); i++) {
            indice.add(String.format(formatoEntrada, entradas.get(i).texto(), pagina));
            pagina += paginas.get(i);
        }
        bloques.add(new DocumentoPdf.Numerada(indice));
        return DocumentoPdf.generar(new DocumentoPdf.Documento(membrete, titulo, null, bloques, null, formatoPagina));
    }

    private static int contar(byte[] pdf) {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return doc.getNumberOfPages();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

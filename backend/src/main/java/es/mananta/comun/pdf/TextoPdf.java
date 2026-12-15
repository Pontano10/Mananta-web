package es.mananta.comun.pdf;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/** Fuentes, limpieza de texto y partición en líneas que caben en un ancho. */
final class TextoPdf {

    static final PDFont NORMAL = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    static final PDFont NEGRITA = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
    static final float MM = 72f / 25.4f;

    private TextoPdf() {
    }

    /**
     * Texto que la fuente puede escribir: saltos de línea y tabuladores pasan a espacio, los caracteres de
     * control desaparecen y los que la fuente no tiene se cambian por «?».
     */
    static String limpio(String texto, PDFont fuente) {
        if (texto == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(texto.length());
        texto.codePoints().forEach(c -> {
            if (c == '\n' || c == '\r' || c == '\t') {
                sb.append(' ');
            } else if (Character.isISOControl(c)) {
                return;
            } else {
                String caracter = new String(Character.toChars(c));
                sb.append(admite(fuente, caracter) ? caracter : "?");
            }
        });
        return sb.toString().strip();
    }

    private static boolean admite(PDFont fuente, String caracter) {
        try {
            fuente.encode(caracter);
            return true;
        } catch (IllegalArgumentException | IOException e) {
            return false;
        }
    }

    /** Ancho en puntos de un texto ya limpio. */
    static float ancho(String texto, PDFont fuente, float tamano) {
        try {
            return fuente.getStringWidth(texto) / 1000f * tamano;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Parte un texto ya limpio en líneas de como mucho {@code anchoMaximo} puntos, por palabras; una palabra
     * más larga que la línea se corta. Como mucho {@code maximoLineas}; si sobra texto, la última acaba en «…».
     */
    static List<String> lineas(String texto, PDFont fuente, float tamano, float anchoMaximo, int maximoLineas) {
        List<String> lineas = new ArrayList<>();
        if (texto.isEmpty()) {
            return lineas;
        }
        StringBuilder actual = new StringBuilder();
        for (String palabra : texto.split(" +")) {
            String candidata = actual.isEmpty() ? palabra : actual + " " + palabra;
            if (ancho(candidata, fuente, tamano) <= anchoMaximo) {
                actual.setLength(0);
                actual.append(candidata);
                continue;
            }
            if (!actual.isEmpty()) {
                lineas.add(actual.toString());
                actual.setLength(0);
            }
            String resto = palabra;
            while (ancho(resto, fuente, tamano) > anchoMaximo) {
                int corte = resto.length() - 1;
                while (corte > 1 && ancho(resto.substring(0, corte), fuente, tamano) > anchoMaximo) {
                    corte--;
                }
                lineas.add(resto.substring(0, corte));
                resto = resto.substring(corte);
            }
            actual.append(resto);
        }
        if (!actual.isEmpty()) {
            lineas.add(actual.toString());
        }
        if (lineas.size() > maximoLineas) {
            List<String> recortadas = new ArrayList<>(lineas.subList(0, maximoLineas));
            String ultima = recortadas.get(maximoLineas - 1);
            while (!ultima.isEmpty() && ancho(ultima + "…", fuente, tamano) > anchoMaximo) {
                ultima = ultima.substring(0, ultima.length() - 1);
            }
            recortadas.set(maximoLineas - 1, ultima + "…");
            return recortadas;
        }
        return lineas;
    }
}

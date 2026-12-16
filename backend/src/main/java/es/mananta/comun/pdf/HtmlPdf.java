package es.mananta.comun.pdf;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import es.mananta.comun.html.SaneadorHtml;

/**
 * Convierte el HTML ya saneado ({@link SaneadorHtml}: párrafos, negrita, cursiva, subrayado, listas,
 * subtítulos y enlaces) en párrafos con formato para el PDF (S25). Cualquier otra etiqueta se ignora y su
 * texto se escribe tal cual; nada se interpreta ni se ejecuta. Los enlaces se escriben como texto seguido de
 * su dirección entre paréntesis.
 */
final class HtmlPdf {

    /** Trozo de texto con un estilo; {@code salto} es un salto de línea ({@code <br>}). */
    record Trozo(String texto, boolean negrita, boolean cursiva, boolean subrayado, boolean salto) {
    }

    enum Tipo { NORMAL, SUBTITULO, ELEMENTO }

    /**
     * Párrafo listo para maquetar. En un elemento de lista, {@code nivel} es la profundidad (1 = primera) y
     * {@code vineta} la marca («•» o «3.»); vacía si continúa el mismo elemento.
     */
    record Parrafo(Tipo tipo, int nivel, String vineta, List<Trozo> trozos) {
    }

    private static final Pattern TOKEN =
            Pattern.compile("<(/?)([a-zA-Z0-9]+)((?:\"[^\"]*\"|'[^']*'|[^'\">])*)>|([^<]+)|(<)");
    private static final Pattern HREF = Pattern.compile("(?i)href\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern ESPACIOS = Pattern.compile("\\s+");

    private final List<Parrafo> parrafos = new ArrayList<>();
    private final Deque<int[]> listas = new ArrayDeque<>();
    private List<Trozo> trozos = new ArrayList<>();
    private Tipo tipo = Tipo.NORMAL;
    private String vineta = "";
    private int negrita;
    private int cursiva;
    private int subrayado;
    private String enlace;
    private StringBuilder textoEnlace;

    private HtmlPdf() {
    }

    static List<Parrafo> parrafos(String html) {
        HtmlPdf lector = new HtmlPdf();
        if (html != null) {
            lector.leer(html);
        }
        lector.cerrarParrafo(false);
        return lector.parrafos;
    }

    private void leer(String html) {
        Matcher m = TOKEN.matcher(html);
        while (m.find()) {
            if (m.group(4) != null) {
                texto(SaneadorHtml.decodificar(m.group(4)));
            } else if (m.group(5) != null) {
                texto("<");
            } else {
                etiqueta(m.group(2).toLowerCase(Locale.ROOT), !m.group(1).isEmpty(), m.group(3));
            }
        }
    }

    private void etiqueta(String nombre, boolean cierre, String atributos) {
        switch (nombre) {
            case "p" -> cerrarParrafo(tipo == Tipo.ELEMENTO);
            case "h3" -> {
                cerrarParrafo(false);
                if (!cierre) {
                    tipo = Tipo.SUBTITULO;
                }
            }
            case "strong", "b" -> negrita += cierre ? -1 : 1;
            case "em", "i" -> cursiva += cierre ? -1 : 1;
            case "u" -> subrayado += cierre ? -1 : 1;
            case "br" -> trozos.add(new Trozo("", false, false, false, true));
            case "ul", "ol" -> {
                cerrarParrafo(false);
                if (cierre) {
                    listas.poll();
                } else {
                    listas.push(new int[] {"ol".equals(nombre) ? 1 : 0, 0});
                }
            }
            case "li" -> {
                cerrarParrafo(false);
                if (!cierre) {
                    tipo = Tipo.ELEMENTO;
                    int[] lista = listas.peek();
                    if (lista == null) {
                        vineta = "•";
                    } else if (lista[0] == 1) {
                        lista[1]++;
                        vineta = lista[1] + ".";
                    } else {
                        vineta = "•";
                    }
                }
            }
            case "a" -> {
                if (cierre) {
                    if (enlace != null && !enlace.isBlank()
                            && !textoEnlace.toString().strip().equalsIgnoreCase(enlace.strip())) {
                        anadir(" (" + enlace.strip() + ")");
                    }
                    enlace = null;
                    textoEnlace = null;
                } else {
                    Matcher href = HREF.matcher(atributos == null ? "" : atributos);
                    enlace = href.find() ? SaneadorHtml.decodificar(href.group(1)) : null;
                    textoEnlace = new StringBuilder();
                }
            }
            default -> {
                // Etiqueta no admitida: se ignora y su texto se escribe como texto normal.
            }
        }
        negrita = Math.max(negrita, 0);
        cursiva = Math.max(cursiva, 0);
        subrayado = Math.max(subrayado, 0);
    }

    private void texto(String texto) {
        String normal = ESPACIOS.matcher(texto).replaceAll(" ");
        if (normal.isEmpty()) {
            return;
        }
        if (textoEnlace != null) {
            textoEnlace.append(normal);
        }
        anadir(normal);
    }

    private void anadir(String texto) {
        trozos.add(new Trozo(texto, negrita > 0 || tipo == Tipo.SUBTITULO, cursiva > 0, subrayado > 0, false));
    }

    /** Termina el párrafo en curso; con {@code seguirElemento}, lo que venga sigue en el mismo elemento de lista. */
    private void cerrarParrafo(boolean seguirElemento) {
        boolean conTexto = trozos.stream().anyMatch(t -> !t.salto() && !t.texto().isBlank());
        if (conTexto) {
            int nivel = tipo == Tipo.ELEMENTO ? Math.max(listas.size(), 1) : 0;
            parrafos.add(new Parrafo(tipo, nivel, tipo == Tipo.ELEMENTO ? vineta : "", List.copyOf(trozos)));
            if (tipo == Tipo.ELEMENTO) {
                vineta = "";
            }
        }
        trozos = new ArrayList<>();
        if (!seguirElemento) {
            tipo = Tipo.NORMAL;
            vineta = "";
        }
    }
}

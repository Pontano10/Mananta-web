package es.mananta.comun.html;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.owasp.html.HtmlPolicyBuilder;
import org.owasp.html.PolicyFactory;

/**
 * Texto con formato que escriben los usuarios (tablón, actas). Se sanea <strong>al guardar</strong> con una
 * lista blanca: párrafos, saltos, negrita, cursiva, subrayado, listas, títulos de nivel 3 y enlaces
 * {@code https}/{@code mailto} (que se abren aparte y sin pasar la página de origen). Todo lo demás
 * desaparece: scripts, estilos, atributos de evento, {@code javascript:}, iframes, imágenes…
 *
 * <p>El frontend lo vuelve a sanear al pintarlo; el correo usa solo {@link #textoPlano(String)}.
 */
public final class SaneadorHtml {

    private static final PolicyFactory POLITICA = new HtmlPolicyBuilder()
            .allowElements("p", "br", "strong", "b", "em", "i", "u", "ul", "ol", "li", "h3", "a")
            .allowUrlProtocols("https", "mailto")
            .allowAttributes("href").onElements("a")
            .requireRelsOnLinks("noopener", "noreferrer", "nofollow")
            .allowAttributes("target").matching(true, "_blank").onElements("a")
            .toFactory();

    private static final Pattern BLOQUE = Pattern.compile("(?i)<\\s*(br|/p|/li|/h3|/ul|/ol)\\b[^>]*>");
    private static final Pattern ETIQUETA = Pattern.compile("<[^>]*>");
    private static final Pattern NUMERICA = Pattern.compile("&#(?:[xX]([0-9a-fA-F]{1,6})|([0-9]{1,7}));");
    private static final Pattern ESPACIOS = Pattern.compile("[ \\t\\x0B\\f\\r]+");
    private static final Pattern LINEAS = Pattern.compile("\\n\\s*\\n+");

    private SaneadorHtml() {
    }

    /** HTML seguro para guardar y mostrar; cadena vacía si no queda nada. */
    public static String sanear(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        String limpio = POLITICA.sanitize(html).strip();
        return textoPlano(limpio).isEmpty() ? "" : limpio;
    }

    /** Texto sin formato (para correos, extractos y comprobar si está vacío): bloques en líneas aparte. */
    public static String textoPlano(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        String texto = BLOQUE.matcher(html).replaceAll("\n");
        texto = ETIQUETA.matcher(texto).replaceAll("");
        texto = decodificar(texto);
        texto = ESPACIOS.matcher(texto).replaceAll(" ");
        texto = LINEAS.matcher(texto).replaceAll("\n\n");
        return texto.lines().map(String::strip).reduce((a, b) -> a + "\n" + b).orElse("").strip();
    }

    /** Cambia las entidades HTML que deja el saneador ({@code &amp;}, {@code &#64;}…) por su carácter. */
    public static String decodificar(String texto) {
        String resultado = NUMERICA.matcher(texto).replaceAll(m -> {
            int codigo = m.group(1) != null ? Integer.parseInt(m.group(1), 16) : Integer.parseInt(m.group(2));
            if (!Character.isValidCodePoint(codigo)) {
                return "";
            }
            return Matcher.quoteReplacement(codigo == 160 ? " " : Character.toString(codigo));
        });
        return resultado.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'").replace("&amp;", "&");
    }

    /** Texto sin formato recortado a {@code maximo} caracteres, con «…» si se ha cortado. */
    public static String extracto(String html, int maximo) {
        String texto = textoPlano(html);
        if (texto.length() <= maximo) {
            return texto;
        }
        return texto.substring(0, Math.max(0, maximo - 1)).strip() + "…";
    }
}

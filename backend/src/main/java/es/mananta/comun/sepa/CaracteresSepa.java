package es.mananta.comun.sepa;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Juego de caracteres de los ficheros SEPA (S30). Es el más conservador: el latín básico de las normas del EPC
 * (EPC217-08), que acepta cualquier banco. <strong>Pendiente de confirmar con el banco de cada entidad</strong>
 * (ESPECIFICACION D-4): si admite más (por ejemplo, «Ñ» y «Ç», que la AEB permite), basta con cambiar las
 * constantes de esta clase y sus pruebas, sin migración.
 */
public final class CaracteresSepa {

    /** Signos admitidos en los textos libres (nombres, concepto), además de letras, números y espacio. */
    static final String SIGNOS_TEXTO = "/-?:().,'+";

    /**
     * Identificadores (referencia del mandato, MsgId, PmtInfId, EndToEndId): mayúsculas, números y signos del juego
     * reducido, sin espacios, sin empezar ni acabar en «/» y sin «//», hasta 35.
     */
    public static final Pattern IDENTIFICADOR = Pattern.compile("^(?!/)(?!.*//)(?!.*/$)[A-Z0-9/?:().,'+-]{1,35}$");

    /** Mensaje para el usuario cuando un identificador no cumple. */
    public static final String AYUDA_IDENTIFICADOR = "La referencia admite hasta 35 letras sin tilde, números y los "
            + "signos - / ? : ( ) . , ' +, sin espacios, sin empezar ni acabar en «/» y sin «//».";

    private static final Pattern MARCAS = Pattern.compile("\\p{M}+");
    private static final Pattern ESPACIOS = Pattern.compile(" {2,}");

    private CaracteresSepa() {
    }

    public static boolean esIdentificador(String texto) {
        return texto != null && IDENTIFICADOR.matcher(texto).matches();
    }

    /**
     * Adapta un texto libre al juego SEPA: quita tildes y diéresis (á→a, ü→u, ñ→n, ç→c), cambia «&» por «Y», quita
     * «º ª €» y cualquier otro carácter pasa a espacio; junta espacios y recorta a {@code maximo}. Nunca devuelve
     * nulo.
     */
    public static String texto(String texto, int maximo) {
        if (texto == null) {
            return "";
        }
        String base = Normalizer.normalize(texto.replace("&", " Y "), Normalizer.Form.NFD);
        base = MARCAS.matcher(base).replaceAll("");
        StringBuilder s = new StringBuilder(base.length());
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            if (c == 'º' || c == 'ª' || c == '€') {
                continue;
            }
            boolean valido = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == ' '
                    || SIGNOS_TEXTO.indexOf(c) >= 0;
            s.append(valido ? c : ' ');
        }
        String limpio = ESPACIOS.matcher(s.toString()).replaceAll(" ").strip();
        return limpio.length() <= maximo ? limpio : limpio.substring(0, maximo).strip();
    }

    /** Identificador a partir de un texto: mayúsculas y solo caracteres válidos (los demás se quitan). */
    public static String identificador(String texto, int maximo) {
        String t = texto(texto, 200).toUpperCase(Locale.ROOT).replace(" ", "");
        t = t.replaceAll("/{2,}", "/").replaceAll("^/+|/+$", "");
        return t.length() <= maximo ? t : t.substring(0, maximo).replaceAll("/+$", "");
    }
}

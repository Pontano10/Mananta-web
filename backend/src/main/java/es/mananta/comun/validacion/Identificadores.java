package es.mananta.comun.validacion;

import java.math.BigInteger;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Comprobaciones de identificadores españoles y bancarios. Todas aceptan el valor con espacios y en
 * minúsculas: {@link #normalizar} da la forma que se guarda.
 */
public final class Identificadores {

    private static final String LETRAS_DNI = "TRWAGMYFPDXBNJZSQVHLCKE";
    private static final Pattern DNI = Pattern.compile("^[0-9]{8}[A-Z]$");
    private static final Pattern NIE = Pattern.compile("^[XYZ][0-9]{7}[A-Z]$");
    private static final Pattern CIF = Pattern.compile("^[ABCDEFGHJKLMNPQRSUVW][0-9]{7}[0-9A-J]$");
    private static final Pattern IBAN = Pattern.compile("^[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}$");
    private static final Pattern ACREEDOR_ES = Pattern.compile("^ES[0-9]{2}[A-Z0-9]{3}[A-Z0-9]{9}$");
    private static final Pattern COLOR = Pattern.compile("^#[0-9A-F]{6}$");

    /** Longitud del IBAN de los países SEPA más habituales; el resto solo se comprueba por formato. */
    private static final Map<String, Integer> LONGITUD_IBAN = Map.ofEntries(
            Map.entry("ES", 24), Map.entry("PT", 25), Map.entry("FR", 27), Map.entry("DE", 22),
            Map.entry("IT", 27), Map.entry("AD", 24), Map.entry("GB", 22), Map.entry("NL", 18),
            Map.entry("BE", 16), Map.entry("IE", 22), Map.entry("LU", 20), Map.entry("AT", 20));

    /** Contraste mínimo de un color de fondo con texto blanco encima (WCAG 2.2 AA, texto normal). */
    public static final double CONTRASTE_MINIMO = 4.5;

    private Identificadores() {
    }

    /** Sin espacios ni guiones y en mayúsculas; {@code null} si queda vacío. */
    public static String normalizar(String valor) {
        if (valor == null) {
            return null;
        }
        String limpio = valor.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        return limpio.isEmpty() ? null : limpio;
    }

    /** DNI, NIE o CIF español con su carácter de control correcto. */
    public static boolean esNifValido(String valor) {
        String nif = normalizar(valor);
        if (nif == null) {
            return false;
        }
        if (DNI.matcher(nif).matches()) {
            return letraDni(Integer.parseInt(nif.substring(0, 8))) == nif.charAt(8);
        }
        if (NIE.matcher(nif).matches()) {
            int prefijo = "XYZ".indexOf(nif.charAt(0));
            return letraDni(Integer.parseInt(prefijo + nif.substring(1, 8))) == nif.charAt(8);
        }
        if (CIF.matcher(nif).matches()) {
            return controlCifValido(nif);
        }
        return false;
    }

    /** DNI o NIE (documento de una persona física, sin CIF) con su letra correcta; admite puntos. */
    public static boolean esDniONieValido(String valor) {
        String nif = normalizarDocumento(valor);
        return nif != null && (DNI.matcher(nif).matches() || NIE.matcher(nif).matches()) && esNifValido(nif);
    }

    /** Como {@link #normalizar}, quitando además los puntos ({@code 12.345.678-Z} → {@code 12345678Z}). */
    public static String normalizarDocumento(String valor) {
        String limpio = normalizar(valor);
        if (limpio == null) {
            return null;
        }
        limpio = limpio.replace(".", "");
        return limpio.isEmpty() ? null : limpio;
    }

    private static char letraDni(int numero) {
        return LETRAS_DNI.charAt(numero % 23);
    }

    private static boolean controlCifValido(String cif) {
        String digitos = cif.substring(1, 8);
        int suma = 0;
        for (int i = 0; i < digitos.length(); i++) {
            int d = digitos.charAt(i) - '0';
            if (i % 2 == 0) {
                int doble = d * 2;
                suma += doble / 10 + doble % 10;
            } else {
                suma += d;
            }
        }
        int control = (10 - suma % 10) % 10;
        char letraControl = "JABCDEFGHI".charAt(control);
        char recibido = cif.charAt(8);
        char inicial = cif.charAt(0);
        // Unos tipos exigen letra, otros número, y los demás admiten ambos.
        if ("PQRSNW".indexOf(inicial) >= 0) {
            return recibido == letraControl;
        }
        if ("ABEH".indexOf(inicial) >= 0) {
            return recibido == (char) ('0' + control);
        }
        return recibido == letraControl || recibido == (char) ('0' + control);
    }

    /** IBAN con formato ISO 13616, longitud del país (si se conoce) y dígitos de control (mod 97). */
    public static boolean esIbanValido(String valor) {
        String iban = normalizar(valor);
        if (iban == null || !IBAN.matcher(iban).matches()) {
            return false;
        }
        Integer longitud = LONGITUD_IBAN.get(iban.substring(0, 2));
        if (longitud != null && iban.length() != longitud) {
            return false;
        }
        return mod97(iban.substring(4) + iban.substring(0, 4)) == 1;
    }

    /**
     * Identificador de acreedor SEPA español: {@code ES}, dos dígitos de control, código comercial de
     * tres caracteres (normalmente {@code 000}) y el NIF. El control se calcula sobre el NIF, sin el
     * código comercial (norma EPC262-08).
     */
    public static boolean esAcreedorSepaValido(String valor) {
        String id = normalizar(valor);
        if (id == null || !ACREEDOR_ES.matcher(id).matches()) {
            return false;
        }
        String nif = id.substring(7);
        if (!esNifValido(nif)) {
            return false;
        }
        return mod97(nif + "ES" + id.substring(2, 4)) == 1;
    }

    /** Calcula el identificador de acreedor SEPA de un NIF con el código comercial indicado. */
    public static String acreedorSepaDe(String nif, String codigoComercial) {
        String limpio = normalizar(nif);
        int control = 98 - mod97(limpio + "ES00");
        return "ES" + String.format("%02d", control) + codigoComercial + limpio;
    }

    private static int mod97(String texto) {
        StringBuilder numerico = new StringBuilder();
        for (char c : texto.toCharArray()) {
            if (Character.isDigit(c)) {
                numerico.append(c);
            } else {
                numerico.append(c - 'A' + 10);
            }
        }
        return new BigInteger(numerico.toString()).mod(BigInteger.valueOf(97)).intValue();
    }

    /** Color {@code #RRGGBB} en mayúsculas, o {@code null}. */
    public static String normalizarColor(String valor) {
        return valor == null || valor.isBlank() ? null : valor.trim().toUpperCase(Locale.ROOT);
    }

    /** Color {@code #RRGGBB} sobre el que el texto blanco tiene contraste suficiente. */
    public static boolean esColorAccesible(String valor) {
        String color = normalizarColor(valor);
        return color != null && COLOR.matcher(color).matches() && contrasteConBlanco(color) >= CONTRASTE_MINIMO;
    }

    /** Relación de contraste WCAG entre el color y el blanco (de 1 a 21). */
    public static double contrasteConBlanco(String color) {
        int rgb = Integer.parseInt(color.substring(1), 16);
        double luminancia = 0.2126 * canal((rgb >> 16) & 0xFF)
                + 0.7152 * canal((rgb >> 8) & 0xFF)
                + 0.0722 * canal(rgb & 0xFF);
        return 1.05 / (luminancia + 0.05);
    }

    private static double canal(int valor) {
        double c = valor / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}

package es.mananta.secretaria;

import java.text.MessageFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.ResourceBundle;

/** Textos de los PDF de actas (S25), en {@code i18n/actas.properties}. */
final class TextosActas {

    static final Locale ES = Locale.forLanguageTag("es");
    private static final ResourceBundle TEXTOS = ResourceBundle.getBundle("i18n.actas", ES);
    private static final DateTimeFormatter FECHA_LARGA = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", ES);
    private static final DateTimeFormatter FECHA_CORTA = DateTimeFormatter.ofPattern("dd/MM/yyyy", ES);

    private TextosActas() {
    }

    static String texto(String clave) {
        return TEXTOS.containsKey(clave) ? TEXTOS.getString(clave) : clave;
    }

    /** Texto con argumentos de {@link MessageFormat}; pasar los números como texto para que no lleven puntos. */
    static String texto(String clave, Object... argumentos) {
        return new MessageFormat(texto(clave), ES).format(argumentos);
    }

    static String fechaLarga(LocalDate fecha) {
        return fecha == null ? "" : FECHA_LARGA.format(fecha);
    }

    static String fechaCorta(LocalDate fecha) {
        return fecha == null ? "" : FECHA_CORTA.format(fecha);
    }
}

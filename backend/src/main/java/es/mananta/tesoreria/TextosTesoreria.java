package es.mananta.tesoreria;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.MessageFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.ResourceBundle;

/** Textos de los PDF y del Excel de Tesorería (S29), en {@code i18n/tesoreria.properties}. */
final class TextosTesoreria {

    static final Locale ES = Locale.forLanguageTag("es");
    private static final ResourceBundle TEXTOS = ResourceBundle.getBundle("i18n.tesoreria", ES);
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy", ES);

    private TextosTesoreria() {
    }

    static String texto(String clave) {
        return TEXTOS.containsKey(clave) ? TEXTOS.getString(clave) : clave;
    }

    static String texto(String clave, Object... argumentos) {
        return new MessageFormat(texto(clave), ES).format(argumentos);
    }

    static String fecha(LocalDate fecha) {
        return fecha == null ? "" : FECHA.format(fecha);
    }

    /** Importe al estilo español: 1.234,50. */
    static String importe(BigDecimal importe) {
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(ES)).format(importe);
    }

    /** Porcentaje al estilo español con un decimal: 12,5 %. */
    static String porcentaje(BigDecimal valor) {
        return new DecimalFormat("#,##0.0", DecimalFormatSymbols.getInstance(ES)).format(valor) + " %";
    }
}

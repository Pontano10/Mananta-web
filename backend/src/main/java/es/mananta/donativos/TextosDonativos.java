package es.mananta.donativos;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.MessageFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.ResourceBundle;

/** Textos del certificado de donativos (S41), en {@code i18n/donativos.properties}. */
final class TextosDonativos {

    static final Locale ES = Locale.forLanguageTag("es");
    private static final ResourceBundle TEXTOS = ResourceBundle.getBundle("i18n.donativos", ES);
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy", ES);
    private static final DateTimeFormatter FECHA_LARGA = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", ES);

    private TextosDonativos() {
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

    static String fechaLarga(LocalDate fecha) {
        return FECHA_LARGA.format(fecha);
    }

    /** Importe al estilo español: 1.234,50. */
    static String importe(BigDecimal importe) {
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(ES)).format(importe);
    }
}

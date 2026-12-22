package es.mananta.suscripcion;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Formato español de importes y fechas para los correos de impago (S40). */
final class TextosImpago {

    private static final Locale ES = Locale.forLanguageTag("es-ES");
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private TextosImpago() {
    }

    static String fecha(LocalDate fecha) {
        return fecha == null ? "" : FECHA.format(fecha);
    }

    /** Importe al estilo español: 1.234,50. */
    static String importe(BigDecimal importe) {
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(ES)).format(importe);
    }
}

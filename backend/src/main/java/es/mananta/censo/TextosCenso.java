package es.mananta.censo;

import java.util.Locale;
import java.util.ResourceBundle;

/** Textos de los ficheros del censo (plantilla y exportación), en {@code i18n/censo.properties}. */
final class TextosCenso {

    private static final ResourceBundle TEXTOS = ResourceBundle.getBundle("i18n.censo", Locale.forLanguageTag("es"));

    private TextosCenso() {
    }

    static String texto(String clave) {
        return TEXTOS.containsKey(clave) ? TEXTOS.getString(clave) : clave;
    }

    static String columna(ColumnaImportacion columna) {
        return texto("columna." + columna.codigo());
    }
}

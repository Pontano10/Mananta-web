package es.mananta.censo;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Columnas del fichero de importación del censo (S18). El código coincide con el campo de
 * {@link es.mananta.censo.api.DatosHermano} cuando lo hay, y es el que viaja en los errores para que la
 * interfaz lo traduzca. Los encabezados se reconocen sin distinguir mayúsculas, tildes, espacios ni signos.
 */
enum ColumnaImportacion {

    NUMERO("numero", "numero", "n", "no", "num", "numerodehermano", "numerohermano"),
    NOMBRE("nombre", "nombre"),
    APELLIDO1("apellido1", "primerapellido", "apellido1", "apellido"),
    APELLIDO2("apellido2", "segundoapellido", "apellido2"),
    DNI("dni", "dninie", "dni", "nie", "nif", "documento"),
    FECHA_NACIMIENTO("fechaNacimiento", "fechadenacimiento", "fechanacimiento", "nacimiento"),
    SEXO("sexo", "sexo"),
    FECHA_ALTA("fechaAlta", "fechadealta", "fechaalta", "alta"),
    EMAIL("email", "correoelectronico", "correo", "email", "mail"),
    TELEFONO("telefono", "telefono", "movil"),
    DIRECCION("direccion", "direccion", "domicilio"),
    CODIGO_POSTAL("codigoPostal", "codigopostal", "cp"),
    LOCALIDAD("localidad", "localidad", "poblacion", "municipio"),
    PROVINCIA("provincia", "provincia"),
    IBAN("iban", "iban", "cuenta", "cuentabancaria"),
    CATEGORIA("categoria", "categoria", "categoriadecuota"),
    NUMERO_PAGADOR("numeroPagador", "numerodelpagador", "numeropagador", "pagador"),
    REFERENCIA_MANDATO("referenciaMandato", "referenciadelmandato", "referenciamandato", "mandato"),
    FECHA_FIRMA_MANDATO("fechaFirmaMandato", "fechadefirmadelmandato", "fechafirmamandato", "fechadefirma"),
    OBSERVACIONES("observaciones", "observaciones", "notas");

    /** Las que tiene que traer el encabezado. */
    static final List<ColumnaImportacion> OBLIGATORIAS = List.of(NOMBRE, APELLIDO1);

    private final String codigo;
    private final List<String> alias;

    ColumnaImportacion(String codigo, String... alias) {
        this.codigo = codigo;
        this.alias = List.of(alias);
    }

    String codigo() {
        return codigo;
    }

    /** Columna que corresponde a un encabezado, si alguna lo reconoce. */
    static Optional<ColumnaImportacion> deEncabezado(String encabezado) {
        String clave = normalizar(encabezado);
        for (ColumnaImportacion columna : values()) {
            if (columna.alias.contains(clave)) {
                return Optional.of(columna);
            }
        }
        return Optional.empty();
    }

    /** Sin tildes, en minúsculas y solo letras y cifras («Nº de hermano» → «ndehermano»). */
    static String normalizar(String texto) {
        String sinTildes = Normalizer.normalize(texto == null ? "" : texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return sinTildes.toLowerCase(Locale.ROOT).replace("º", "").replace("ª", "").replaceAll("[^a-z0-9]", "");
    }
}

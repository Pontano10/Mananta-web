package es.mananta.comun.correo;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Imagen de la entidad en sus correos.
 *
 * @param nombre        nombre de la entidad; el remitente es {@code "<nombre> vía Mananta"}
 * @param colorPrimario color de la cabecera ({@code #rrggbb}); si no es válido se usa el de Mananta
 * @param logotipoUrl   dirección HTTPS pública del logotipo, o {@code null}
 * @param responderA    dirección de respuesta de la entidad ({@code Reply-To}), o {@code null}
 */
public record MarcaCorreo(String nombre, String colorPrimario, String logotipoUrl, String responderA) {

    /** Granate de Mananta: contraste ≥ 4,5:1 con texto blanco. */
    public static final String COLOR_MANANTA = "#6b1d2e";

    private static final Pattern COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");

    public MarcaCorreo {
        Objects.requireNonNull(nombre, "nombre");
        colorPrimario = colorPrimario != null && COLOR.matcher(colorPrimario).matches() ? colorPrimario : COLOR_MANANTA;
        logotipoUrl = logotipoUrl != null && logotipoUrl.startsWith("https://") ? logotipoUrl : null;
        responderA = responderA == null || responderA.isBlank() ? null : responderA.strip();
    }

    /** Marca con los valores por defecto de Mananta. */
    public static MarcaCorreo deNombre(String nombre) {
        return new MarcaCorreo(nombre, null, null, null);
    }
}

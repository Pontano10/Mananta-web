package es.mananta.comun.validacion;

import es.mananta.comun.error.ExcepcionNegocio;

/**
 * Nombre de un elemento de un catálogo editable por la entidad (cargos, actos…): sin espacios sobrantes,
 * no vacío y de 100 caracteres como mucho.
 */
public final class NombreCatalogo {

    public static final int MAXIMO = 100;

    private NombreCatalogo() {
    }

    /** Quita espacios sobrantes; {@code 422 validacion} en el campo {@code nombre} si queda vacío o largo. */
    public static String normalizar(String nombre) {
        String limpio = nombre == null ? "" : nombre.strip().replaceAll("\\s+", " ");
        if (limpio.isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("nombre", "Escribe un nombre.");
        }
        if (limpio.length() > MAXIMO) {
            throw ExcepcionNegocio.campoInvalido("nombre", "El nombre tiene " + MAXIMO + " caracteres como mucho.");
        }
        return limpio;
    }
}

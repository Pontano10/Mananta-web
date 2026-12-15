package es.mananta.censo.api;

import java.util.List;
import java.util.UUID;

/**
 * Propuesta de renumeración por antigüedad (S16): los activos de 1 a N por antigüedad y los de baja a
 * continuación, en su orden anterior. Se confirma enviando la {@code huella}; si el censo ha cambiado,
 * la confirmación se rechaza.
 *
 * @param huella  identifica la propuesta (qué número toca a cada ficha)
 * @param total   fichas del censo
 * @param cambios solo las fichas cuyo número cambia
 */
public record Renumeracion(String huella, int total, List<Cambio> cambios) {

    public record Cambio(UUID id, String nombre, String apellido1, String apellido2, EstadoHermano estado,
            int numeroActual, int numeroNuevo) {
    }
}

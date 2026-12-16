package es.mananta.secretaria.api;

import java.util.UUID;

/**
 * Elemento de un envío (S26). {@code referencia} es el id del acta o del documento; {@code disponible} es
 * falso si la versión enviada del documento ya no existe.
 */
public record ElementoEnvioVista(int orden, TipoElementoEnvio tipo, UUID referencia, String titulo,
        boolean disponible) {
}

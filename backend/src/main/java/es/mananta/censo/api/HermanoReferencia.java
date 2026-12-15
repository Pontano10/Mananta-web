package es.mananta.censo.api;

import java.util.UUID;

/** Otro hermano citado en una ficha (su pagador o aquellos de los que es pagador), sin datos sensibles. */
public record HermanoReferencia(UUID id, int numero, String nombre, String apellido1, String apellido2,
        EstadoHermano estado) {
}

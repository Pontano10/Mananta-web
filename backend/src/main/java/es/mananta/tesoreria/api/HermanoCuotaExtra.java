package es.mananta.tesoreria.api;

import java.util.UUID;

/** Un hermano de la cuota, sin datos sensibles. */
public record HermanoCuotaExtra(UUID id, int numero, String nombre) {
}

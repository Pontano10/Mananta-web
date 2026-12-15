package es.mananta.entidad.api;

import java.util.UUID;

/**
 * La entidad activa ha cambiado su regla de antigüedad (S16). Se publica dentro de la transacción del
 * cambio para que el censo recalcule la antigüedad de sus hermanos en la misma transacción.
 */
public record ReglaAntiguedadCambiada(UUID entidadId, ReglaAntiguedad regla) {
}

package es.mananta.entidad.api;

import java.util.UUID;

/**
 * La entidad activa va a cambiar el día de inicio de su ejercicio. Se publica dentro de la transacción del cambio,
 * antes de guardarlo: quien ya haya usado ejercicios con las fechas anteriores (tesorería) puede impedirlo lanzando
 * una excepción de negocio.
 */
public record InicioEjercicioCambiando(UUID entidadId) {
}

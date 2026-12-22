package es.mananta.suscripcion.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import es.mananta.entidad.api.EstadoEntidad;

/**
 * Suscripción de una entidad (S38): estado, prueba, desde cuándo está activa, tramos de su plan y cuota de hoy.
 * Sin plan, {@code tramos} está vacío. {@code impago}, si tiene uno abierto (S40).
 */
public record SuscripcionEntidad(UUID entidadId, EstadoEntidad estado, LocalDate finPrueba, LocalDate activaDesde,
        List<TramoPlan> tramos, CuotaMensual cuota, ImpagoEntidad impago) {
}

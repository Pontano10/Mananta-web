package es.mananta.reservas.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Aprobar, rechazar o cancelar una reserva (S37). {@code motivo} es obligatorio al rechazar y al cancelar (se
 * envía al hermano); {@code sinCoste} solo vale al aprobar (no emite recibo).
 */
public record DatosResolucionReserva(@NotNull Long version, @Size(max = 300) String motivo, Boolean sinCoste) {
}

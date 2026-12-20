package es.mananta.reservas.api;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Lo que pide un hermano desde el portal (S37). En franjas por horas, {@code horaInicio} y {@code horas} son
 * obligatorias; en las demás se ignoran. El importe lo calcula siempre el servidor.
 */
public record DatosSolicitudReserva(
        @NotNull UUID espacioId,
        @NotNull UUID franjaId,
        @NotNull LocalDate fecha,
        LocalTime horaInicio,
        @Min(1) @Max(24) Integer horas,
        @NotBlank @Size(max = 300) String uso,
        @Min(1) @Max(10000) Integer personas,
        Boolean aceptaNormas) {
}

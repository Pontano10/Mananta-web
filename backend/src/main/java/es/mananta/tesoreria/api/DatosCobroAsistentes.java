package es.mananta.tesoreria.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Quién pagó en mano una cuota extraordinaria (S49): se cobra lo pendiente de todos sus recibos de esa cuota,
 * aunque sean de pagadores distintos. Sin fecha, hoy.
 */
public record DatosCobroAsistentes(@NotEmpty @Size(max = 1000) List<@NotNull UUID> hermanos, LocalDate fecha,
        @NotNull MedioCobro medio, @Size(max = 200) String nota) {
}

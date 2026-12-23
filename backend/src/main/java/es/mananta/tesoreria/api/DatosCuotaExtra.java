package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Datos de una cuota extraordinaria. {@code version} solo se exige al editar. Una cuota emitida solo admite
 * cambiar la descripción. Sin {@code frecuencia}, los plazos son mensuales (S28). Con alcance {@code ASISTENTES},
 * {@code convocatoriaId} es obligatoria y {@code categorias} filtra a los presentes (vacía = todos) (S49).
 */
public record DatosCuotaExtra(@NotBlank @Size(max = 150) String concepto, @Size(max = 1000) String descripcion,
        @NotNull BigDecimal importe, @NotNull LocalDate fechaCargo, @Min(1) @Max(60) Integer plazos,
        Fraccionamiento frecuencia, @NotNull AlcanceCuotaExtra alcance, @Size(max = 200) List<UUID> categorias,
        @Size(max = 5000) List<UUID> hermanos, Long version, UUID convocatoriaId) {
}

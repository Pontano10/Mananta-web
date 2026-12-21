package es.mananta.suscripcion.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Generar la remesa de Mananta (S39). {@code totalEsperado} es el de la vista previa sin las entidades excluidas: si no
 * coincide con lo que calcula el servidor, {@code 409 cuotas_cambiadas}.
 */
public record DatosRemesaCobro(@NotNull YearMonth mes, @NotNull LocalDate fechaCobro,
        @Size(max = 1000) List<UUID> entidadesExcluidas, @NotNull BigDecimal totalEsperado) {
}

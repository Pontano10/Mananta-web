package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Generar una remesa. {@code totalEsperado} es el total que vio la persona en la vista previa: si los recibos
 * cambian entretanto, la remesa no se crea ({@code 409 recibos_cambiados}).
 */
public record DatosRemesa(@NotNull LocalDate fechaCobro, LocalDate hasta, @NotNull FormaEnvioRemesa formaEnvio,
        @Size(max = 5000) List<UUID> pagadoresExcluidos,
        @NotNull @Digits(integer = 10, fraction = 2) BigDecimal totalEsperado) {
}

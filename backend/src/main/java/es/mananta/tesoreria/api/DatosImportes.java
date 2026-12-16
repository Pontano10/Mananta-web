package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Cuotas anuales de un ejercicio: una por categoría, como mucho una vez cada una. */
public record DatosImportes(@NotEmpty @Size(max = 200) List<@Valid @NotNull Importe> importes) {

    public record Importe(@NotNull UUID categoriaId,
            @NotNull @DecimalMin("0.00") @DecimalMax("9999.99") @Digits(integer = 4, fraction = 2) BigDecimal importe) {
    }
}

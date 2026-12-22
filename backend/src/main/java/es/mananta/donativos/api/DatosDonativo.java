package es.mananta.donativos.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Registro de un donativo. Dinerario: importe y medio; {@code yaEnLibro} evita el apunte automático (para donativos
 * ya apuntados a mano). En especie: descripción del bien, su valoración en {@code importe} y el documento que acredita
 * la entrega. {@code confirmarDeclarado} confirma registrarlo en un año cuyo modelo 182 ya se generó (E10).
 */
public record DatosDonativo(@NotNull UUID donanteId, @NotNull LocalDate fecha, @NotNull TipoDonativo tipo,
        @NotNull @DecimalMin("0.01") @DecimalMax("9999999999.99") @Digits(integer = 10, fraction = 2) BigDecimal importe,
        MedioDonativo medio, Boolean yaEnLibro, @Size(max = 500) String descripcion, @Size(max = 200) String documento,
        @Size(max = 200) String concepto, Boolean confirmarDeclarado) {
}

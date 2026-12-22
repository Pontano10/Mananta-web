package es.mananta.donativos.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Petición del fichero del modelo 182: número de justificante (13 cifras, empieza por 182), tipo y, en una
 * sustitutiva, el justificante de la declaración que sustituye.
 */
public record DatosFicheroModelo182(
        @NotNull @Pattern(regexp = "182[0-9]{10}", message = "El justificante tiene 13 cifras y empieza por 182.") String justificante,
        @NotNull TipoDeclaracion182 tipo,
        @Pattern(regexp = "182[0-9]{10}", message = "El justificante tiene 13 cifras y empieza por 182.") String justificanteAnterior) {
}

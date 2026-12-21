package es.mananta.suscripcion.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Anular una remesa de Mananta; {@code confirmado} hace falta si ya se descargó o llegó su fecha (S39). */
public record DatosAnulacionCobro(@NotBlank @Size(max = 300) String motivo, Boolean confirmado) {
}

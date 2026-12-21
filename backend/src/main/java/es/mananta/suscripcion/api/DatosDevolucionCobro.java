package es.mananta.suscripcion.api;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Marcar a mano como devuelto un cargo de una remesa de Mananta (S39). Sin fecha, hoy. */
public record DatosDevolucionCobro(@NotBlank @Size(max = 4) String motivo, LocalDate fecha) {
}

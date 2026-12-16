package es.mananta.secretaria.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Diligencia para un acta aprobada (S25): texto sin formato. */
public record DatosDiligencia(@NotBlank @Size(max = 1000) String texto) {
}

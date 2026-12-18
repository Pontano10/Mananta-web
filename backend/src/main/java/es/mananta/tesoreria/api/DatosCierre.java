package es.mananta.tesoreria.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Confirmación escrita del cierre: «CERRAR 2025» (o «CERRAR 2025/2026»). */
public record DatosCierre(@NotBlank @Size(max = 30) String confirmacion) {
}

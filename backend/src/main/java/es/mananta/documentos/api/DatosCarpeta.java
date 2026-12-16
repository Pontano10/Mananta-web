package es.mananta.documentos.api;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Crear, renombrar o mover una carpeta (S23). Sin padre, va en la raíz. */
public record DatosCarpeta(@NotBlank @Size(max = 100) String nombre, UUID padreId) {
}

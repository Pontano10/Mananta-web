package es.mananta.documentos.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Datos editables de un documento (S23). Sin carpeta, va en la raíz. Con visibilidad {@code SELECCION}, al
 * menos un perfil o un hermano.
 */
public record DatosDocumento(
        @NotBlank @Size(max = 150) String titulo,
        @Size(max = 1000) String descripcion,
        UUID carpetaId,
        @NotNull VisibilidadDocumento visibilidad,
        @Size(max = 200) List<UUID> perfiles,
        @Size(max = 5000) List<UUID> hermanos) {

    public List<UUID> perfilesONada() {
        return perfiles == null ? List.of() : perfiles;
    }

    public List<UUID> hermanosONada() {
        return hermanos == null ? List.of() : hermanos;
    }
}

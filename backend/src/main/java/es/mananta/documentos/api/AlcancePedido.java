package es.mananta.documentos.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Visibilidad y selección de las que se quiere saber a cuántas personas llegarían (S23). */
public record AlcancePedido(@NotNull VisibilidadDocumento visibilidad, @Size(max = 200) List<UUID> perfiles,
        @Size(max = 5000) List<UUID> hermanos) {
}

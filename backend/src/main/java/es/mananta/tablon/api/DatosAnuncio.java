package es.mananta.tablon.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Datos editables de un anuncio (S21). El cuerpo llega en HTML y se sanea con lista blanca antes de
 * guardarlo. Con destino {@code SELECCION}, al menos un perfil o un hermano.
 */
public record DatosAnuncio(
        @NotBlank @Size(max = 150) String titulo,
        @Size(max = 20000) String cuerpoHtml,
        @NotNull DestinoAnuncio destino,
        LocalDate caducaEl,
        @Size(max = 200) List<UUID> perfiles,
        @Size(max = 5000) List<UUID> hermanos) {

    public List<UUID> perfilesONada() {
        return perfiles == null ? List.of() : perfiles;
    }

    public List<UUID> hermanosONada() {
        return hermanos == null ? List.of() : hermanos;
    }
}

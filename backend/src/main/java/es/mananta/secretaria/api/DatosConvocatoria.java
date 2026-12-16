package es.mananta.secretaria.api;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Datos editables de una convocatoria (S24). Fecha y horas son locales de {@code Europe/Madrid}; la segunda
 * convocatoria es el mismo día. Sin título se usa el nombre del tipo de acto. Con destino {@code SELECCION},
 * al menos un perfil o un hermano. Una vez convocada solo cambian fecha, horas, lugar y observaciones.
 */
public record DatosConvocatoria(
        @NotNull UUID tipoActoId,
        @Size(max = 150) String titulo,
        @NotNull LocalDate fecha,
        @NotNull LocalTime horaPrimera,
        LocalTime horaSegunda,
        @Size(max = 200) String lugar,
        @Size(max = 2000) String observaciones,
        @NotNull @Size(max = 100) List<String> puntos,
        @NotNull DestinoConvocatoria destino,
        @Size(max = 200) List<UUID> perfiles,
        @Size(max = 5000) List<UUID> hermanos) {

    public List<UUID> perfilesONada() {
        return perfiles == null ? List.of() : perfiles;
    }

    public List<UUID> hermanosONada() {
        return hermanos == null ? List.of() : hermanos;
    }
}

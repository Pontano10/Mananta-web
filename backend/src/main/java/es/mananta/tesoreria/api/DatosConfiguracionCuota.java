package es.mananta.tesoreria.api;

import jakarta.validation.constraints.NotNull;

public record DatosConfiguracionCuota(@NotNull Fraccionamiento fraccionamiento, boolean prorrateoAltas) {
}

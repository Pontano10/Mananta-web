package es.mananta.secretaria.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** Quórum en porcentaje de convocados (S24). En primera, nulo = mitad más uno; en segunda, 0 o nulo = sin mínimo. */
public record DatosQuorum(@Min(0) @Max(100) Integer quorumPrimera, @Min(0) @Max(100) Integer quorumSegunda) {

    public int segundaONada() {
        return quorumSegunda == null ? 0 : quorumSegunda;
    }
}

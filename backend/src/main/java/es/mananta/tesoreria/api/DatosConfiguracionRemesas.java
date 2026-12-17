package es.mananta.tesoreria.api;

import jakarta.validation.constraints.NotNull;

/** Forma de envío que se propone en cada remesa nueva. */
public record DatosConfiguracionRemesas(@NotNull FormaEnvioRemesa formaEnvio) {
}

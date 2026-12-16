package es.mananta.tesoreria.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/** Recibos que van juntos en un solo PDF (hasta 200). */
public record DatosPdfRecibos(@NotEmpty @Size(max = 200) List<UUID> recibos) {
}

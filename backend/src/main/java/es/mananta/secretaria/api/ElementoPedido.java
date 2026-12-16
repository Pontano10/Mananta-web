package es.mananta.secretaria.api;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/** Elemento elegido para un envío (S26): el id del acta o del documento. */
public record ElementoPedido(@NotNull TipoElementoEnvio tipo, @NotNull UUID id) {
}

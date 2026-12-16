package es.mananta.secretaria.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Fila del registro de envíos (S26). */
public record EnvioResumen(UUID id, Instant creado, String asunto, int elementos, int destinatarios,
        LocalDate caducaEl, boolean revocado) {
}

package es.mananta.secretaria.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Enlace vigente de un hermano en un envío (S26). {@code correo} es el estado del correo (PENDIENTE, ENVIANDO,
 * ENVIADO, FALLIDO) o {@code null} si ya se purgó.
 */
public record DestinatarioEnvioVista(UUID id, int numero, String nombre, String correo, LocalDate caducaEl,
        Instant revocadoEn, Instant primerAcceso, Instant ultimoAcceso, int consultas, int descargas) {
}

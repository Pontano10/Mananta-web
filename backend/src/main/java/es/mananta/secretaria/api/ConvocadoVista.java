package es.mananta.secretaria.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Un convocado (S24). {@code conCorreo} dice si hoy tiene dirección; {@code recibidaEn}, cuándo se le envió
 * la convocatoria a esa dirección (nulo si aún no). Nunca se muestra la dirección.
 */
public record ConvocadoVista(
        UUID id,
        UUID hermanoId,
        Integer numero,
        String nombre,
        boolean conCorreo,
        Instant recibidaEn,
        Confirmacion confirmacion,
        Asistencia asistencia) {
}

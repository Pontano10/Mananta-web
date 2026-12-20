package es.mananta.reservas.api;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** Una franja de un espacio (S36). {@code dias}: 1 = lunes … 7 = domingo, en orden. */
public record FranjaVista(UUID id, String nombre, TipoFranja tipo, LocalTime horaInicio, LocalTime horaFin,
        Integer duracionMinHoras, Integer duracionMaxHoras, List<Integer> dias, BigDecimal coste, long version) {
}

package es.mananta.secretaria.api;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Una convocatoria en el portal de un convocado (S24). La lista lleva {@code puntos} vacío; el detalle, el
 * orden del día. {@code puedeConfirmar} es verdadero hasta la hora de la primera convocatoria.
 */
public record ConvocatoriaPortal(
        UUID id,
        String titulo,
        String tipoActo,
        LocalDate fecha,
        LocalTime horaPrimera,
        LocalTime horaSegunda,
        Instant primera,
        String lugar,
        String observaciones,
        List<String> puntos,
        EstadoConvocatoria estado,
        Confirmacion miConfirmacion,
        boolean puedeConfirmar) {
}

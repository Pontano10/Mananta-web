package es.mananta.reservas.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/**
 * Una reserva (S37). Fecha y horas son de {@code Europe/Madrid}; sin horas, es el día completo. {@code importe}
 * es nulo si es gratis. En el portal, los datos del hermano y {@code chocaConAprobada} no se rellenan.
 * {@code reciboPorRevisar}: cancelada con un recibo que tenía cobros o estaba en remesa (E8); no sale en el portal.
 */
public record ReservaVista(
        UUID id,
        UUID espacioId,
        String espacioNombre,
        String franjaNombre,
        TipoFranja tipoFranja,
        LocalDate fecha,
        LocalTime horaInicio,
        LocalTime horaFin,
        BigDecimal importe,
        String uso,
        Integer personas,
        EstadoReserva estado,
        String motivo,
        boolean sinCoste,
        UUID hermanoId,
        Integer hermanoNumero,
        String hermanoNombre,
        Instant creado,
        Instant resuelta,
        UUID reciboId,
        boolean chocaConAprobada,
        boolean reciboPorRevisar,
        long version) {
}

package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Un cobro de un recibo; los anulados llevan {@code anulado} y su motivo. */
public record CobroVista(UUID id, LocalDate fecha, BigDecimal importe, MedioCobro medio, String nota,
        Instant creado, Instant anulado, String motivoAnulacion) {
}

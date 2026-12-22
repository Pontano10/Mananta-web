package es.mananta.donativos.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Un donativo con el nombre de su donante. {@code enLibro}: tiene apunte automático en el libro. */
public record DonativoVista(UUID id, UUID donanteId, String donante, LocalDate fecha, TipoDonativo tipo,
        BigDecimal importe, MedioDonativo medio, boolean enLibro, String descripcion, String documento, String concepto,
        EstadoDonativo estado, String motivo, Instant anulado) {
}

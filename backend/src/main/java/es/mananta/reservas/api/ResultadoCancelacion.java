package es.mananta.reservas.api;

/**
 * Reserva cancelada por la entidad (S37). {@code reciboPorRevisar}: tenía un recibo con cobros o en una remesa y no se
 * ha anulado; lo revisa Tesorería.
 */
public record ResultadoCancelacion(ReservaVista reserva, boolean reciboPorRevisar) {
}

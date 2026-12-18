package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Movimiento del libro. Los automáticos llevan el recibo, la remesa o la factura de origen ({@code reciboId}, {@code remesaId},
 * {@code facturaId})
 * para enlazarlos; {@code editable} es falso en los automáticos y con el ejercicio cerrado.
 */
public record MovimientoVista(UUID id, int ejercicio, LocalDate fecha, TipoMovimiento tipo, UUID cuentaId,
        String cuenta, UUID cuentaDestinoId, String cuentaDestino, UUID categoriaId, String categoria,
        BigDecimal importe, String concepto, String nota, OrigenMovimiento origen, UUID reciboId, UUID remesaId,
        UUID facturaId, boolean editable, long version) {
}

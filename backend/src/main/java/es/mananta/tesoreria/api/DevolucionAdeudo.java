package es.mananta.tesoreria.api;

import java.time.LocalDate;
import java.util.UUID;

/**
 * La devolución de un cargo (S31). {@code revisarCuenta}: el motivo indica que la cuenta o el mandato del pagador no
 * sirven. {@code reciboGastosId}: recibo de gastos de devolución, si se cargó.
 */
public record DevolucionAdeudo(LocalDate fecha, String motivo, OrigenDevolucion origen, boolean revisarCuenta,
        UUID reciboGastosId) {
}

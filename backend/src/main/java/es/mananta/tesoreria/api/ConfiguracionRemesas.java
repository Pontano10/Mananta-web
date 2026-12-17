package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Lo que necesita la pantalla de nueva remesa: forma de envío por defecto, fechas de cobro mínima y sugerida, si
 * la entidad tiene completos sus datos de acreedor (nombre, IBAN e identificador SEPA) y los gastos de devolución
 * que se proponen (S31; 0 = ninguno).
 */
public record ConfiguracionRemesas(FormaEnvioRemesa formaEnvio, LocalDate fechaCobroMinima,
        LocalDate fechaCobroSugerida, boolean acreedorCompleto, BigDecimal gastosDevolucion) {
}

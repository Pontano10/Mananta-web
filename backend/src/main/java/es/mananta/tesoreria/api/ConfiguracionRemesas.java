package es.mananta.tesoreria.api;

import java.time.LocalDate;

/**
 * Lo que necesita la pantalla de nueva remesa: forma de envío por defecto, fechas de cobro mínima y sugerida, y si
 * la entidad tiene completos sus datos de acreedor (nombre, IBAN e identificador SEPA).
 */
public record ConfiguracionRemesas(FormaEnvioRemesa formaEnvio, LocalDate fechaCobroMinima,
        LocalDate fechaCobroSugerida, boolean acreedorCompleto) {
}

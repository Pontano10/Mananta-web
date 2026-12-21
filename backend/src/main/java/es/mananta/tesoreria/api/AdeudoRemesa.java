package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import es.mananta.comun.sepa.SecuenciaAdeudo;

/**
 * Un cargo al banco: un pagador con su mandato y sus recibos. El IBAN solo va enmascarado (cuatro últimos).
 * {@code id} y {@code devolucion} solo vienen en una remesa ya generada (S31).
 */
public record AdeudoRemesa(UUID pagadorId, Integer pagadorNumero, String titular, String ibanFinal,
        String mandatoReferencia, LocalDate mandatoFechaFirma, SecuenciaAdeudo secuencia, String concepto,
        BigDecimal importe, List<ReciboAdeudo> recibos, UUID id, DevolucionAdeudo devolucion) {
}

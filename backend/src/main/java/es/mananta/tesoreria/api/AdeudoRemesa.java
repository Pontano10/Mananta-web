package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Un cargo al banco: un pagador con su mandato y sus recibos. El IBAN solo va enmascarado (cuatro últimos). */
public record AdeudoRemesa(UUID pagadorId, Integer pagadorNumero, String titular, String ibanFinal,
        String mandatoReferencia, LocalDate mandatoFechaFirma, SecuenciaAdeudo secuencia, String concepto,
        BigDecimal importe, List<ReciboAdeudo> recibos) {
}

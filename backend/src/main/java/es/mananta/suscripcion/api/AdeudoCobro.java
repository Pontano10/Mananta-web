package es.mananta.suscripcion.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import es.mananta.comun.sepa.SecuenciaAdeudo;

/** Cargo de una entidad en una remesa de Mananta (S39), con el IBAN enmascarado. */
public record AdeudoCobro(UUID id, UUID entidadId, String titular, SecuenciaAdeudo secuencia,
        String mandatoReferencia, String ibanFinal, String concepto, BigDecimal importe, List<YearMonth> meses,
        LocalDate devueltoFecha, String devueltoMotivo) {
}

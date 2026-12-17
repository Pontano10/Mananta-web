package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Una devolución del fichero que se aplicará: el cargo, su pagador, sus recibos y el motivo del banco (S31). */
public record DevolucionPrevista(UUID remesaId, String remesaReferencia, UUID adeudoId, String endToEndId,
        UUID pagadorId, Integer pagadorNumero, String titular, int recibos, BigDecimal importe, String motivo,
        boolean revisarCuenta, LocalDate fecha) {
}

package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.UUID;

/** Recibos de un pagador que no pueden entrar en la remesa, y por qué. */
public record ExclusionRemesa(UUID pagadorId, Integer pagadorNumero, String titular, MotivoExclusion motivo,
        int recibos, BigDecimal importe) {
}

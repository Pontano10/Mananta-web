package es.mananta.suscripcion.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import es.mananta.comun.sepa.SecuenciaAdeudo;

/** Cargo de una entidad en la vista previa de la remesa de Mananta (S39), con el IBAN enmascarado. */
public record CargoPrevisto(UUID entidadId, String entidad, SecuenciaAdeudo secuencia, String mandatoReferencia,
        String ibanFinal, List<CuotaPrevista> cuotas, BigDecimal importe) {
}

package es.mananta.suscripcion.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Mandato SEPA (CORE) de una entidad con Mananta (S39), con el IBAN enmascarado.
 *
 * @param caducado vigente pero con 36 meses sin cobros (no se puede usar)
 */
public record MandatoEntidad(UUID id, String referencia, String titular, String ibanFinal, LocalDate fechaFirma,
        EstadoMandatoEntidad estado, LocalDate fechaUltimoCobro, boolean caducado, String motivoCancelacion,
        Instant creado) {
}

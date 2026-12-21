package es.mananta.suscripcion.api;

import java.time.YearMonth;
import java.util.UUID;

/** Entidad que no entra en la remesa y por qué; {@code desde} es su primer mes de cobro si aún no le toca (S39). */
public record EntidadExcluida(UUID entidadId, String entidad, MotivoExclusionCobro motivo, YearMonth desde) {
}

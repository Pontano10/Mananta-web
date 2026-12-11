package es.mananta.comun.auditoria;

import java.util.Map;
import java.util.UUID;

/**
 * Evento de auditoría con usuario y entidad explícitos, para los casos en que aún no hay contexto de
 * entidad (login, salida). Lo normal es usar {@link Auditor#registrar}, que los toma del contexto.
 *
 * @param recursoId identificador del recurso afectado (nunca un dato personal: un UUID, un número…)
 * @param detalle   datos adicionales sin datos personales (ver {@link Auditor})
 */
public record EventoAuditoria(
        String accion,
        String recurso,
        Object recursoId,
        ResultadoAuditoria resultado,
        UUID usuarioId,
        UUID entidadId,
        Map<String, ?> detalle) {
}

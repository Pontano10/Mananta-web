package es.mananta.comun.auditoria;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Una fila de la auditoría tal como se guarda. */
public record RegistroAuditoria(UUID id, Instant instante, UUID usuarioId, UUID entidadId, String accion,
        String recurso, String recursoId, ResultadoAuditoria resultado, String ip, Map<String, Object> detalle) {
}

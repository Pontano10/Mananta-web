package es.mananta.comun.auditoria;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Acceso a la tabla {@code auditoria}. Solo inserta: no hay ni habrá métodos para modificar o borrar
 * (lo comprueba una prueba), y además la base de datos lo impide con un disparador (V5).
 */
@Repository
class RegistroAuditoria {

    private final JdbcClient jdbc;

    RegistroAuditoria(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Inserta en la transacción en curso, si la hay. */
    void insertar(UUID usuarioId, UUID entidadId, String accion, String recurso, String recursoId,
            ResultadoAuditoria resultado, String ip, String peticion, String detalleJson) {
        jdbc.sql("""
                INSERT INTO auditoria
                    (id, instante, usuario_id, entidad_id, accion, recurso, recurso_id, resultado, ip, peticion, detalle)
                VALUES
                    (:id, clock_timestamp(), :usuario, :entidad, :accion, :recurso, :recursoId, :resultado, :ip,
                     :peticion, CAST(:detalle AS jsonb))
                """)
                .param("id", UUID.randomUUID())
                .param("usuario", usuarioId)
                .param("entidad", entidadId)
                .param("accion", accion)
                .param("recurso", recurso)
                .param("recursoId", recursoId)
                .param("resultado", resultado.name())
                .param("ip", ip)
                .param("peticion", peticion)
                .param("detalle", detalleJson)
                .update();
    }
}

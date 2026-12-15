package es.mananta.comun.auditoria;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Acceso a la tabla {@code auditoria}. Solo inserta y consulta: no tiene, ni debe tener, métodos para
 * modificar o borrar (lo comprueba una prueba; la base de datos además lo impide con un disparador).
 */
@Repository
class RepositorioAuditoria {

    private static final TypeReference<Map<String, Object>> MAPA = new TypeReference<>() {
    };

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    RepositorioAuditoria(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    void insertar(UUID usuarioId, UUID entidadId, String accion, String recurso, String recursoId,
            ResultadoAuditoria resultado, String ip, Map<String, Object> detalle) {
        jdbc.update("""
                INSERT INTO auditoria (usuario_id, entidad_id, accion, recurso, recurso_id, resultado, ip, detalle)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb)
                """, usuarioId, entidadId, accion, recurso, recursoId, resultado.name(), ip,
                json.writeValueAsString(detalle));
    }

    /** Registros de un usuario y una acción desde un instante. */
    long contarDesde(UUID usuarioId, String accion, Instant desde) {
        Long total = jdbc.queryForObject(
                "SELECT count(*) FROM auditoria WHERE usuario_id = ? AND accion = ? AND instante >= ?", Long.class,
                usuarioId, accion, Timestamp.from(desde));
        return total == null ? 0 : total;
    }

    /** Últimos registros de una entidad, del más reciente al más antiguo. */
    List<RegistroAuditoria> ultimosDeEntidad(UUID entidadId, int limite) {
        return jdbc.query("SELECT * FROM auditoria WHERE entidad_id = ? ORDER BY instante DESC, id DESC LIMIT ?",
                this::registro, entidadId, limite);
    }

    /** Últimos registros de un usuario, del más reciente al más antiguo. */
    List<RegistroAuditoria> ultimosDeUsuario(UUID usuarioId, int limite) {
        return jdbc.query("SELECT * FROM auditoria WHERE usuario_id = ? ORDER BY instante DESC, id DESC LIMIT ?",
                this::registro, usuarioId, limite);
    }

    /** Registros de una petición ({@code X-Request-Id}), para localizar lo ocurrido a partir de un log. */
    List<RegistroAuditoria> dePeticion(String peticion) {
        return jdbc.query("SELECT * FROM auditoria WHERE detalle ->> 'peticion' = ? ORDER BY instante, id",
                this::registro, peticion);
    }

    private RegistroAuditoria registro(ResultSet fila, int numero) throws SQLException {
        return new RegistroAuditoria(
                fila.getObject("id", UUID.class),
                fila.getTimestamp("instante").toInstant(),
                fila.getObject("usuario_id", UUID.class),
                fila.getObject("entidad_id", UUID.class),
                fila.getString("accion"),
                fila.getString("recurso"),
                fila.getString("recurso_id"),
                ResultadoAuditoria.valueOf(fila.getString("resultado")),
                fila.getString("ip"),
                json.readValue(fila.getString("detalle"), MAPA));
    }
}

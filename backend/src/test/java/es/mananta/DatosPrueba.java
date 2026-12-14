package es.mananta;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

import es.mananta.ServidorOidcSimulado.Persona;

/**
 * Fixtures de multientidad (el alta de entidades por pantalla llega en S08). Escriben con SQL directo:
 * no dependen del contexto de entidad. Siempre datos inventados.
 */
public final class DatosPrueba {

    private final JdbcTemplate jdbc;

    public DatosPrueba(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public UUID entidad(String nombre, String tipo) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO entidad (id, tipo, nombre, slug, estado) VALUES (?, ?, ?, ?, 'ACTIVA')",
                id, tipo, nombre, "e-" + id);
        return id;
    }

    public UUID corporacion(String nombre) {
        return entidad(nombre, "CORPORACION");
    }

    public UUID cofradia(String nombre) {
        return entidad(nombre, "COFRADIA");
    }

    /** Da de alta a la persona como usuario (como si ya hubiera entrado) y devuelve su id. */
    public UUID usuario(Persona persona) {
        jdbc.update("INSERT INTO usuario (id, sub, email, nombre) VALUES (?, ?, ?, ?) ON CONFLICT (sub) DO NOTHING",
                UUID.randomUUID(), persona.sub(), persona.email(), persona.nombre());
        return jdbc.queryForObject("SELECT id FROM usuario WHERE sub = ?", UUID.class, persona.sub());
    }

    /** Membresía activa de la persona en las entidades indicadas. */
    public UUID usuarioEn(Persona persona, UUID... entidades) {
        UUID usuario = usuario(persona);
        for (UUID entidad : entidades) {
            jdbc.update("INSERT INTO membresia (id, entidad_id, usuario_id) VALUES (?, ?, ?)",
                    UUID.randomUUID(), entidad, usuario);
        }
        return usuario;
    }

    public void estadoEntidad(UUID entidad, String estado) {
        jdbc.update("UPDATE entidad SET estado = ? WHERE id = ?", estado, entidad);
    }

    public void bajaMembresia(UUID usuario, UUID entidad) {
        jdbc.update("UPDATE membresia SET estado = 'BAJA', hasta = CURRENT_DATE WHERE usuario_id = ? AND entidad_id = ?",
                usuario, entidad);
    }

    /**
     * Da a la persona el perfil indicado ({@code ADMINISTRADOR}, {@code TESORERIA}…) en la entidad,
     * creando el perfil si la entidad aún no lo tiene.
     */
    public void perfil(UUID usuario, UUID entidad, String codigo) {
        jdbc.update("""
                INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable)
                VALUES (?, ?, ?, ?, 'BASE', false) ON CONFLICT (entidad_id, codigo) DO NOTHING""",
                UUID.randomUUID(), entidad, codigo, codigo);
        jdbc.update("""
                INSERT INTO membresia_perfil (membresia_id, perfil_id, entidad_id)
                SELECT m.id, p.id, m.entidad_id FROM membresia m
                JOIN perfil p ON p.entidad_id = m.entidad_id AND p.codigo = ?
                WHERE m.usuario_id = ? AND m.entidad_id = ?""", codigo, usuario, entidad);
    }
}

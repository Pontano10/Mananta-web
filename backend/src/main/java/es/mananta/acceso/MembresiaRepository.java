package es.mananta.acceso;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface MembresiaRepository extends JpaRepository<Membresia, UUID> {

    @Query("""
            select m.entidadId from Membresia m
            where m.usuarioId = :usuarioId and m.estado = es.mananta.acceso.EstadoMembresia.ACTIVA
            """)
    List<UUID> entidadesActivas(@Param("usuarioId") UUID usuarioId);

    /** Ficha vinculada a la membresía activa de la persona en la entidad (S20), o {@code null}. */
    @Query("""
            select m.hermanoId from Membresia m
            where m.usuarioId = :usuarioId and m.entidadId = :entidadId
              and m.estado = es.mananta.acceso.EstadoMembresia.ACTIVA
            """)
    Optional<UUID> hermanoVinculado(@Param("usuarioId") UUID usuarioId, @Param("entidadId") UUID entidadId);

    /** Persona cuya membresía activa en la entidad está vinculada a la ficha (E8), o vacío. */
    @Query("""
            select m.usuarioId from Membresia m
            where m.hermanoId = :hermanoId and m.entidadId = :entidadId
              and m.estado = es.mananta.acceso.EstadoMembresia.ACTIVA
            """)
    List<UUID> usuariosVinculados(@Param("hermanoId") UUID hermanoId, @Param("entidadId") UUID entidadId);

    boolean existsByUsuarioIdAndEntidadIdAndEstado(UUID usuarioId, UUID entidadId, EstadoMembresia estado);

    /** Códigos de los perfiles de la membresía activa de la persona en la entidad. */
    @Query(nativeQuery = true, value = """
            SELECT p.codigo FROM membresia m
            JOIN membresia_perfil mp ON mp.membresia_id = m.id AND mp.entidad_id = m.entidad_id
            JOIN perfil p ON p.id = mp.perfil_id AND p.entidad_id = m.entidad_id
            WHERE m.usuario_id = :usuarioId AND m.entidad_id = :entidadId AND m.estado = 'ACTIVA'
            """)
    List<String> codigosDePerfiles(@Param("usuarioId") UUID usuarioId, @Param("entidadId") UUID entidadId);

    /**
     * Permisos ({@code MODULO:NIVEL}) que la matriz da a los perfiles de la membresía activa de la persona
     * en la entidad. SQL nativo: filtra por la entidad de forma explícita.
     */
    @Query(nativeQuery = true, value = """
            SELECT pp.modulo || ':' || pp.nivel FROM membresia m
            JOIN membresia_perfil mp ON mp.membresia_id = m.id AND mp.entidad_id = m.entidad_id
            JOIN permiso_perfil pp ON pp.perfil_id = mp.perfil_id AND pp.entidad_id = m.entidad_id
            WHERE m.usuario_id = :usuarioId AND m.entidad_id = :entidadId AND m.estado = 'ACTIVA'
            """)
    List<String> permisosDeMatriz(@Param("usuarioId") UUID usuarioId, @Param("entidadId") UUID entidadId);

    /** Perfiles de la membresía activa de la persona en la entidad (S21). */
    @Query(nativeQuery = true, value = """
            SELECT mp.perfil_id FROM membresia m
            JOIN membresia_perfil mp ON mp.membresia_id = m.id AND mp.entidad_id = m.entidad_id
            WHERE m.usuario_id = :usuarioId AND m.entidad_id = :entidadId AND m.estado = 'ACTIVA'
            """)
    List<UUID> perfilesDe(@Param("usuarioId") UUID usuarioId, @Param("entidadId") UUID entidadId);

    /**
     * Personas con membresía activa en la entidad que tienen alguno de los perfiles (S21): usuario, ficha
     * vinculada, nombre y correo de su cuenta. Sin repetir personas. SQL nativo: filtra por la entidad.
     */
    @Query(nativeQuery = true, value = """
            SELECT DISTINCT m.usuario_id, m.hermano_id, u.nombre, u.email FROM membresia m
            JOIN membresia_perfil mp ON mp.membresia_id = m.id AND mp.entidad_id = m.entidad_id
            JOIN usuario u ON u.id = m.usuario_id
            WHERE m.entidad_id = :entidadId AND m.estado = 'ACTIVA' AND mp.perfil_id IN (:perfiles)
            """)
    List<Object[]> personasConPerfiles(@Param("entidadId") UUID entidadId, @Param("perfiles") List<UUID> perfiles);

    /** Personas con membresía activa en la entidad (S34): usuario, ficha vinculada, nombre y correo de su cuenta. */
    @Query(nativeQuery = true, value = """
            SELECT m.usuario_id, m.hermano_id, u.nombre, u.email FROM membresia m
            JOIN usuario u ON u.id = m.usuario_id
            WHERE m.entidad_id = :entidadId AND m.estado = 'ACTIVA'
            """)
    List<Object[]> personasActivas(@Param("entidadId") UUID entidadId);
}

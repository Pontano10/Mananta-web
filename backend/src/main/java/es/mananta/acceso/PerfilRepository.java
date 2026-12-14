package es.mananta.acceso;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import es.mananta.acceso.api.TipoPerfil;

interface PerfilRepository extends JpaRepository<Perfil, UUID> {

    /** Perfiles de la entidad activa (filtro común), en el orden de presentación. */
    List<Perfil> findAllByOrderByOrdenAscNombreAsc();

    /** Perfiles de un tipo en la entidad activa, en el orden de presentación. */
    List<Perfil> findAllByTipoOrderByOrdenAscNombreAsc(TipoPerfil tipo);

    /** ¿Hay en la entidad activa otro perfil con ese nombre, sin distinguir mayúsculas? */
    boolean existsByNombreIgnoreCaseAndIdNot(String nombre, UUID id);

    /** De los códigos indicados, los que existen en la entidad activa. */
    @Query("select p.codigo from Perfil p where p.codigo in :codigos")
    List<String> codigosExistentes(@Param("codigos") Collection<String> codigos);

    @Query("select coalesce(max(p.orden), -1) from Perfil p")
    int ordenMaximo();

    /**
     * ¿Lo tiene alguna persona o una invitación pendiente? SQL nativo: no pasa por el filtro común, así
     * que filtra por la entidad de forma explícita.
     */
    @Query(value = """
            select exists (select 1 from membresia_perfil mp where mp.perfil_id = :perfil and mp.entidad_id = :entidad)
                or exists (select 1 from acceso_pendiente ap where ap.entidad_id = :entidad
                           and ap.estado = 'PENDIENTE' and :codigo = any (ap.perfiles))""", nativeQuery = true)
    boolean enUso(@Param("entidad") UUID entidad, @Param("perfil") UUID perfil, @Param("codigo") String codigo);
}

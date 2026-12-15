package es.mananta.acceso;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PermisoPerfilRepository extends JpaRepository<PermisoPerfil, UUID> {

    /** Fila de un perfil de la entidad activa (filtro común). */
    List<PermisoPerfil> findAllByPerfilId(UUID perfilId);

    /** Vacía la fila de un perfil de la entidad indicada, antes de guardarla de nuevo. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PermisoPerfil p where p.perfilId = :perfilId and p.entidadId = :entidadId")
    void vaciarFila(@Param("perfilId") UUID perfilId, @Param("entidadId") UUID entidadId);
}

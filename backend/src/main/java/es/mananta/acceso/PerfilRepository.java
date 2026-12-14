package es.mananta.acceso;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PerfilRepository extends JpaRepository<Perfil, UUID> {

    /** Perfiles de la entidad activa (filtro común), en el orden de presentación. */
    List<Perfil> findAllByOrderByOrdenAscNombreAsc();

    /** De los códigos indicados, los que existen en la entidad activa. */
    @Query("select p.codigo from Perfil p where p.codigo in :codigos")
    List<String> codigosExistentes(@Param("codigos") java.util.Collection<String> codigos);
}

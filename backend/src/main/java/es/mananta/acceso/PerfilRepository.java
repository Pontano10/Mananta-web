package es.mananta.acceso;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface PerfilRepository extends JpaRepository<Perfil, UUID> {

    /** Perfiles de la entidad activa (filtro común), en el orden de presentación. */
    List<Perfil> findAllByOrderByOrdenAscNombreAsc();
}

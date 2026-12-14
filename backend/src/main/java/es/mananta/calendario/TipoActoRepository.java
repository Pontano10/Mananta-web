package es.mananta.calendario;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface TipoActoRepository extends JpaRepository<TipoActo, UUID> {

    /** Actos de la entidad activa (filtro común), en el orden de presentación. */
    List<TipoActo> findAllByOrderByOrdenAscNombreAsc();

    /** ¿Hay en la entidad activa otro acto con ese nombre, sin distinguir mayúsculas? */
    boolean existsByNombreIgnoreCaseAndIdNot(String nombre, UUID id);
}

package es.mananta.documentos;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Carpetas de la entidad activa: todas las consultas pasan por el filtro común (ADR-0003). */
interface CarpetaRepository extends JpaRepository<Carpeta, UUID> {

    List<Carpeta> findAllByOrderByNombreAsc();

    boolean existsByPadreId(UUID padreId);
}

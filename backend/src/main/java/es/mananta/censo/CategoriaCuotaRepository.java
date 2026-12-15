package es.mananta.censo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Categorías de la entidad activa: todas las consultas pasan por el filtro común (ADR-0003). */
interface CategoriaCuotaRepository extends JpaRepository<CategoriaCuota, UUID> {

    List<CategoriaCuota> findAllByOrderByOrdenAscNombreAsc();

    Optional<CategoriaCuota> findByPorDefectoTrue();

    boolean existsByNombreIgnoreCaseAndIdNot(String nombre, UUID id);
}

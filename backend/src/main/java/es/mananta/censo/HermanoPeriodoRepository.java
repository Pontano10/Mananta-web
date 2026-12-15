package es.mananta.censo;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Periodos de la entidad activa: pasan por el filtro común (ADR-0003). */
interface HermanoPeriodoRepository extends JpaRepository<HermanoPeriodo, UUID> {

    List<HermanoPeriodo> findByHermanoIdOrderByFechaAlta(UUID hermanoId);
}

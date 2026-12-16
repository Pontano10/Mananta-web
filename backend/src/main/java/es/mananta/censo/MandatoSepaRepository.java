package es.mananta.censo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import es.mananta.censo.api.EstadoMandato;

/** Mandatos de la entidad activa: todas las consultas pasan por el filtro común (ADR-0003). */
interface MandatoSepaRepository extends JpaRepository<MandatoSepa, UUID> {

    /** Del más reciente al más antiguo. */
    List<MandatoSepa> findByHermanoIdOrderByFechaFirmaDescCreadoDesc(UUID hermanoId);

    Optional<MandatoSepa> findByHermanoIdAndEstado(UUID hermanoId, EstadoMandato estado);

    List<MandatoSepa> findByHermanoIdInAndEstado(List<UUID> hermanos, EstadoMandato estado);

    boolean existsByReferenciaAndIdNot(String referencia, UUID id);

    /** Hermanos con un mandato en el estado indicado (S27: forma de pago prevista de un recibo). */
    @Query("select m.hermanoId from MandatoSepa m where m.estado = :estado")
    List<UUID> hermanosConMandato(@Param("estado") EstadoMandato estado);

    /** Referencias usadas en la entidad (S18: la importación no puede repetirlas). */
    @Query("select m.referencia from MandatoSepa m")
    List<String> referencias();
}

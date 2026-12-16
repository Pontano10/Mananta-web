package es.mananta.secretaria;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import es.mananta.secretaria.api.EstadoConvocatoria;
import jakarta.persistence.LockModeType;

/** Convocatorias de la entidad activa: todas las consultas pasan por el filtro común (ADR-0003). */
interface ConvocatoriaRepository extends JpaRepository<Convocatoria, UUID> {

    /** En un rango de primera convocatoria. */
    Page<Convocatoria> findByPrimeraGreaterThanEqualAndPrimeraLessThan(Instant desde, Instant hasta, Pageable pagina);

    /** Por estado, en un rango de primera convocatoria. */
    Page<Convocatoria> findByEstadoAndPrimeraGreaterThanEqualAndPrimeraLessThan(EstadoConvocatoria estado,
            Instant desde, Instant hasta, Pageable pagina);

    /** Bloquea la convocatoria hasta el final de la transacción: dos envíos a la vez van uno tras otro. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Convocatoria c where c.id = :id")
    Optional<Convocatoria> bloquear(@Param("id") UUID id);

    boolean existsByTipoActoId(UUID tipoActoId);

    /** Convocatorias (no borradores) en las que está la persona por su ficha o por su acceso. */
    @Query("""
            select c from Convocatoria c where c.estado <> es.mananta.secretaria.api.EstadoConvocatoria.BORRADOR
               and exists (select v.id from Convocado v where v.convocatoriaId = c.id
                           and (v.hermanoId = :hermano or v.usuarioId = :usuario))
             order by c.primera desc, c.id
            """)
    List<Convocatoria> deLaPersona(@Param("hermano") UUID hermano, @Param("usuario") UUID usuario);

    List<Convocatoria> findByIdIn(Collection<UUID> ids);

    /** Convocatorias celebradas que aún no tienen acta (S25), de la más reciente a la más antigua. */
    @Query("""
            select c from Convocatoria c where c.estado = es.mananta.secretaria.api.EstadoConvocatoria.CELEBRADA
               and not exists (select a.id from Acta a where a.convocatoriaId = c.id)
             order by c.primera desc, c.id
            """)
    List<Convocatoria> celebradasSinActa();
}

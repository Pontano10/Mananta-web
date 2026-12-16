package es.mananta.secretaria;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import es.mananta.secretaria.api.EstadoActa;
import jakarta.persistence.LockModeType;

/** Actas de la entidad activa: todas las consultas pasan por el filtro común (ADR-0003). */
interface ActaRepository extends JpaRepository<Acta, UUID> {

    Page<Acta> findByAnio(int anio, Pageable pagina);

    Page<Acta> findByEstado(EstadoActa estado, Pageable pagina);

    Page<Acta> findByAnioAndEstado(int anio, EstadoActa estado, Pageable pagina);

    List<Acta> findByAnioAndEstadoOrderByNumero(int anio, EstadoActa estado);

    Optional<Acta> findByConvocatoriaId(UUID convocatoriaId);

    boolean existsByConvocatoriaId(UUID convocatoriaId);

    /** Bloquea el acta hasta el final de la transacción: dos cambios a la vez van uno tras otro. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Acta a where a.id = :id")
    Optional<Acta> bloquear(@Param("id") UUID id);

    /** Mayor número aprobado de un año (0 si no hay). Llamar con el cerrojo de numeración tomado. */
    @Query("select coalesce(max(a.numero), 0) from Acta a where a.anio = :anio")
    int ultimoNumero(@Param("anio") int anio);

    /**
     * Cerrojo de la transacción para numerar las actas de una entidad y año: dos aprobaciones a la vez no
     * repiten número. Se libera solo al terminar la transacción.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(hashtextextended(cast(:clave as text), 25))) c",
            nativeQuery = true)
    long cerrojoNumeracion(@Param("clave") String clave);
}

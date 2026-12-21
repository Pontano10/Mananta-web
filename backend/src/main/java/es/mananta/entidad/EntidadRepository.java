package es.mananta.entidad;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import es.mananta.entidad.api.EstadoEntidad;
import es.mananta.entidad.api.TipoEntidad;
import jakarta.persistence.LockModeType;

interface EntidadRepository extends JpaRepository<Entidad, UUID> {

    boolean existsBySlug(String slug);

    /** Entidades en prueba cuya prueba terminó antes de {@code hoy} (S38). */
    @Query("SELECT e.id FROM Entidad e WHERE e.estado = es.mananta.entidad.api.EstadoEntidad.PRUEBA"
            + " AND e.finPrueba < :hoy ORDER BY e.finPrueba, e.id")
    List<UUID> pruebasVencidas(@Param("hoy") LocalDate hoy);

    /** La entidad bloqueada para cambiar su estado sin pisar otro cambio a la vez. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM Entidad e WHERE e.id = :id")
    Optional<Entidad> bloquear(@Param("id") UUID id);

    boolean existsByCifAndIdNot(String cif, UUID id);

    /** Listado de plataforma: texto en nombre, localidad o CIF (sin distinguir mayúsculas). */
    @Query("""
            SELECT e FROM Entidad e
            WHERE (:patron IS NULL
                   OR lower(e.nombre) LIKE :patron ESCAPE '\\'
                   OR lower(e.localidad) LIKE :patron ESCAPE '\\'
                   OR lower(e.cif) LIKE :patron ESCAPE '\\')
              AND (:tipo IS NULL OR e.tipo = :tipo)
              AND (:estado IS NULL OR e.estado = :estado)
            """)
    Page<Entidad> buscar(@Param("patron") String patron, @Param("tipo") TipoEntidad tipo,
            @Param("estado") EstadoEntidad estado, Pageable pagina);
}

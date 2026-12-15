package es.mananta.censo;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import es.mananta.censo.api.EstadoHermano;
import jakarta.persistence.LockModeType;

/** Fichas de la entidad activa: todas las consultas pasan por el filtro común (ADR-0003). */
interface HermanoRepository extends JpaRepository<Hermano, UUID>, JpaSpecificationExecutor<Hermano> {

    @Query("select coalesce(max(h.numero), 0) + 1 from Hermano h")
    int siguienteNumero();

    boolean existsByNumeroAndIdNot(int numero, UUID id);

    boolean existsByDniHuellaAndIdNot(String dniHuella, UUID id);

    // --- Categorías y pagador (S17) --------------------------------------------------------------

    boolean existsByCategoriaCuotaId(UUID categoriaCuotaId);

    /** Pares (categoría, número de fichas). */
    @Query("select h.categoriaCuotaId, count(h) from Hermano h group by h.categoriaCuotaId")
    List<Object[]> contarPorCategoria();

    /** Fichas cuyo pagador es el indicado, por número. */
    List<Hermano> findByPagadorIdOrderByNumero(UUID pagadorId);

    boolean existsByPagadorId(UUID pagadorId);

    /** Pagador actual de una ficha leído de la base (no de la caché de la sesión). */
    @Query("select h.pagadorId from Hermano h where h.id = :id")
    UUID pagadorDe(@Param("id") UUID id);

    /** Estado actual de una ficha leído de la base. */
    @Query("select h.estado from Hermano h where h.id = :id")
    EstadoHermano estadoDe(@Param("id") UUID id);

    /**
     * Bloquea las fichas indicadas hasta el final de la transacción, en orden de id para que dos
     * asignaciones cruzadas no se bloqueen entre sí.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from Hermano h where h.id in :ids order by h.id")
    List<Hermano> bloquear(@Param("ids") List<UUID> ids);
}

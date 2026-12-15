package es.mananta.censo;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import es.mananta.censo.api.EstadoHermano;
import jakarta.persistence.LockModeType;

/** Fichas de la entidad activa: todas las consultas pasan por el filtro común (ADR-0003). */
interface HermanoRepository extends JpaRepository<Hermano, UUID> {

    @Query("select coalesce(max(h.numero), 0) + 1 from Hermano h")
    int siguienteNumero();

    boolean existsByNumeroAndIdNot(int numero, UUID id);

    boolean existsByDniHuellaAndIdNot(String dniHuella, UUID id);

    /** Todo el censo o solo los de un estado ({@code null}, todos). */
    @Query("""
            select h from Hermano h where (:estado is null or h.estado = :estado)
               and (:categoria is null or h.categoriaCuotaId = :categoria)""")
    Page<Hermano> listar(@Param("estado") EstadoHermano estado, @Param("categoria") UUID categoria, Pageable pagina);

    @Query("""
            select h from Hermano h where h.dniHuella = :huella and (:estado is null or h.estado = :estado)
               and (:categoria is null or h.categoriaCuotaId = :categoria)""")
    Page<Hermano> findByDniHuella(@Param("huella") String dniHuella, @Param("estado") EstadoHermano estado,
            @Param("categoria") UUID categoria, Pageable pagina);

    /** Por nombre o apellidos (texto ya normalizado, con comodines y escapado con «!») o por número exacto. */
    @Query("""
            select h from Hermano h
             where (h.nombreBusqueda like :patron escape '!' or h.numero = :numero)
               and (:estado is null or h.estado = :estado)
               and (:categoria is null or h.categoriaCuotaId = :categoria)""")
    Page<Hermano> buscar(@Param("patron") String patron, @Param("numero") int numero,
            @Param("estado") EstadoHermano estado, @Param("categoria") UUID categoria, Pageable pagina);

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

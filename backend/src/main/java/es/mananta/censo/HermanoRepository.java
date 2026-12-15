package es.mananta.censo;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Fichas de la entidad activa: todas las consultas pasan por el filtro común (ADR-0003). */
interface HermanoRepository extends JpaRepository<Hermano, UUID> {

    @Query("select coalesce(max(h.numero), 0) + 1 from Hermano h")
    int siguienteNumero();

    boolean existsByNumeroAndIdNot(int numero, UUID id);

    boolean existsByDniHuellaAndIdNot(String dniHuella, UUID id);

    Page<Hermano> findByDniHuella(String dniHuella, Pageable pagina);

    /** Por nombre o apellidos (texto ya normalizado, con comodines y escapado con «!») o por número exacto. */
    @Query("""
            select h from Hermano h
             where h.nombreBusqueda like :patron escape '!' or h.numero = :numero""")
    Page<Hermano> buscar(@Param("patron") String patron, @Param("numero") int numero, Pageable pagina);
}

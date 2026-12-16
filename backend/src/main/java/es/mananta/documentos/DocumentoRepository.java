package es.mananta.documentos;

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

import jakarta.persistence.LockModeType;

/**
 * Documentos de la entidad activa: todas las consultas pasan por el filtro común (ADR-0003). Las del
 * portal repiten el mismo filtro de visibilidad: publicado y (para todos, o solo cargos y tengo cargo, o mi
 * ficha o alguno de mis perfiles está en la selección). Ficha, perfiles y cargo salen siempre de la sesión.
 */
interface DocumentoRepository extends JpaRepository<Documento, UUID> {

    String VISIBLE = """
            (d.visibilidad = es.mananta.documentos.api.VisibilidadDocumento.TODOS
               or (d.visibilidad = es.mananta.documentos.api.VisibilidadDocumento.SOLO_CARGOS and :conCargo = true)
               or (d.visibilidad = es.mananta.documentos.api.VisibilidadDocumento.SELECCION
                   and exists (select x.id from DocumentoDestinatario x where x.documentoId = d.id
                               and (x.hermanoId = :hermano or x.perfilId in :perfiles))))
            """;

    Page<Documento> findByCarpetaId(UUID carpetaId, Pageable pagina);

    Page<Documento> findByCarpetaIdIsNull(Pageable pagina);

    /** Búsqueda por título en toda la biblioteca; {@code patron} ya en minúsculas y con comodines escapados. */
    @Query("select d from Documento d where lower(d.titulo) like :patron escape '!'")
    Page<Documento> buscar(@Param("patron") String patron, Pageable pagina);

    boolean existsByCarpetaId(UUID carpetaId);

    /** Documentos de cada carpeta (directamente en ella). */
    @Query("select d.carpetaId, count(d) from Documento d where d.carpetaId is not null group by d.carpetaId")
    List<Object[]> contarPorCarpeta();

    @Query("select d from Documento d where d.carpetaId = :carpeta and " + VISIBLE)
    Page<Documento> visiblesEnCarpeta(@Param("carpeta") UUID carpeta, @Param("conCargo") boolean conCargo,
            @Param("hermano") UUID hermano, @Param("perfiles") Collection<UUID> perfiles, Pageable pagina);

    @Query("select d from Documento d where d.carpetaId is null and " + VISIBLE)
    Page<Documento> visiblesEnRaiz(@Param("conCargo") boolean conCargo, @Param("hermano") UUID hermano,
            @Param("perfiles") Collection<UUID> perfiles, Pageable pagina);

    @Query("select d from Documento d where lower(d.titulo) like :patron escape '!' and " + VISIBLE)
    Page<Documento> visiblesBuscando(@Param("patron") String patron, @Param("conCargo") boolean conCargo,
            @Param("hermano") UUID hermano, @Param("perfiles") Collection<UUID> perfiles, Pageable pagina);

    /** Carpetas que contienen directamente algún documento que puedo ver. */
    @Query("select distinct d.carpetaId from Documento d where d.carpetaId is not null and " + VISIBLE)
    List<UUID> carpetasConVisibles(@Param("conCargo") boolean conCargo, @Param("hermano") UUID hermano,
            @Param("perfiles") Collection<UUID> perfiles);

    @Query("select d from Documento d where d.id = :id and " + VISIBLE)
    Optional<Documento> visible(@Param("id") UUID id, @Param("conCargo") boolean conCargo,
            @Param("hermano") UUID hermano, @Param("perfiles") Collection<UUID> perfiles);

    /** Publicados o con versión nueva desde {@code desde}, del más reciente al más antiguo. */
    @Query("select d from Documento d where d.novedadEn >= :desde and " + VISIBLE + " order by d.novedadEn desc, d.id")
    List<Documento> recientes(@Param("desde") Instant desde, @Param("conCargo") boolean conCargo,
            @Param("hermano") UUID hermano, @Param("perfiles") Collection<UUID> perfiles, Pageable limite);

    /** Bloquea el documento hasta el final de la transacción (versiones y cambios van uno tras otro). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Documento d where d.id = :id")
    Optional<Documento> bloquear(@Param("id") UUID id);
}

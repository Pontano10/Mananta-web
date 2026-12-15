package es.mananta.tablon;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import es.mananta.tablon.api.EstadoAnuncio;
import jakarta.persistence.LockModeType;

/** Anuncios de la entidad activa: todas las consultas pasan por el filtro común (ADR-0003). */
interface AnuncioRepository extends JpaRepository<Anuncio, UUID> {

    Page<Anuncio> findByEstado(EstadoAnuncio estado, Pageable pagina);

    /** Publicados vigentes (sin caducidad o que caducan hoy o después). */
    @Query("""
            select a from Anuncio a where a.estado = es.mananta.tablon.api.EstadoAnuncio.PUBLICADO
              and (a.caducaEl is null or a.caducaEl >= :hoy)
            """)
    Page<Anuncio> vigentes(@Param("hoy") LocalDate hoy, Pageable pagina);

    /** Publicados cuya caducidad ya ha pasado. */
    @Query("""
            select a from Anuncio a where a.estado = es.mananta.tablon.api.EstadoAnuncio.PUBLICADO
              and a.caducaEl < :hoy
            """)
    Page<Anuncio> caducados(@Param("hoy") LocalDate hoy, Pageable pagina);

    /**
     * Anuncios que ve una persona en su portal: publicados, vigentes y dirigidos a todos, a su ficha o a
     * alguno de sus perfiles. Ficha y perfiles salen siempre de la sesión.
     */
    @Query("""
            select a from Anuncio a where a.estado = es.mananta.tablon.api.EstadoAnuncio.PUBLICADO
              and (a.caducaEl is null or a.caducaEl >= :hoy)
              and (a.destino = es.mananta.tablon.api.DestinoAnuncio.TODOS
                   or exists (select d.id from AnuncioDestinatario d where d.anuncioId = a.id
                              and (d.hermanoId = :hermano or d.perfilId in :perfiles)))
            """)
    Page<Anuncio> visiblesPara(@Param("hoy") LocalDate hoy, @Param("hermano") UUID hermano,
            @Param("perfiles") Collection<UUID> perfiles, Pageable pagina);

    /** El mismo filtro que {@link #visiblesPara} para un anuncio concreto. */
    @Query("""
            select a from Anuncio a where a.id = :id and a.estado = es.mananta.tablon.api.EstadoAnuncio.PUBLICADO
              and (a.caducaEl is null or a.caducaEl >= :hoy)
              and (a.destino = es.mananta.tablon.api.DestinoAnuncio.TODOS
                   or exists (select d.id from AnuncioDestinatario d where d.anuncioId = a.id
                              and (d.hermanoId = :hermano or d.perfilId in :perfiles)))
            """)
    Optional<Anuncio> visiblePara(@Param("id") UUID id, @Param("hoy") LocalDate hoy, @Param("hermano") UUID hermano,
            @Param("perfiles") Collection<UUID> perfiles);

    /** Bloquea el anuncio hasta el final de la transacción: dos publicaciones a la vez van una tras otra. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Anuncio a where a.id = :id")
    Optional<Anuncio> bloquear(@Param("id") UUID id);
}

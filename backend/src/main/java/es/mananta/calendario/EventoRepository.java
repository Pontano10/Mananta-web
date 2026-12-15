package es.mananta.calendario;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Eventos de la entidad activa: todas las consultas pasan por el filtro común (ADR-0003). */
interface EventoRepository extends JpaRepository<Evento, UUID> {

    /**
     * Eventos que se solapan con [desde, hasta): empiezan antes de que acabe el rango y terminan después de
     * que empiece (o, sin hora de fin, empiezan dentro). Con {@code conCargo} falso, solo los de todos.
     */
    @Query("""
            select e from Evento e where e.inicio < :hasta
              and (e.fin > :desde or e.inicio >= :desde)
              and (:conCargo = true or e.visibilidad = es.mananta.calendario.api.VisibilidadEvento.TODOS)
            order by e.inicio, e.titulo, e.id
            """)
    List<Evento> enRango(@Param("desde") Instant desde, @Param("hasta") Instant hasta,
            @Param("conCargo") boolean conCargo);

    /** El mismo filtro de visibilidad para un evento concreto. */
    @Query("""
            select e from Evento e where e.id = :id
              and (:conCargo = true or e.visibilidad = es.mananta.calendario.api.VisibilidadEvento.TODOS)
            """)
    Optional<Evento> visible(@Param("id") UUID id, @Param("conCargo") boolean conCargo);

    /** Próximos eventos no cancelados: los que aún no han terminado, por orden de inicio. */
    @Query("""
            select e from Evento e where e.cancelado = false
              and (e.fin > :ahora or e.inicio >= :ahora)
              and (:conCargo = true or e.visibilidad = es.mananta.calendario.api.VisibilidadEvento.TODOS)
            order by e.inicio, e.titulo, e.id
            """)
    List<Evento> proximos(@Param("ahora") Instant ahora, @Param("conCargo") boolean conCargo, Pageable limite);

    boolean existsByTipoActoId(UUID tipoActoId);
}

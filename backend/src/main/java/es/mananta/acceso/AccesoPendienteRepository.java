package es.mananta.acceso;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import es.mananta.acceso.api.EstadoAcceso;
import jakarta.persistence.LockModeType;

/** Accesos pendientes de la entidad activa (filtro común). */
interface AccesoPendienteRepository extends JpaRepository<AccesoPendiente, UUID> {

    List<AccesoPendiente> findAllByOrderByCreadoDesc(Limit limite);

    /**
     * Carga con bloqueo de fila: la tarea de envío actualiza la misma fila con SQL directo y no se deben
     * pisar los cambios (p. ej. anular mientras se envía).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AccesoPendiente a where a.id = :id")
    java.util.Optional<AccesoPendiente> bloquear(@Param("id") UUID id);

    boolean existsByEmailAndEstado(String email, EstadoAcceso estado);

    /** Invitaciones creadas por una persona desde un instante, en cualquier entidad (límite de frecuencia). */
    @Query(nativeQuery = true, value = "SELECT count(*) FROM acceso_pendiente WHERE creado_por = :usuario AND creado >= :desde")
    long creadasPorDesde(@Param("usuario") UUID usuario, @Param("desde") Instant desde);
}

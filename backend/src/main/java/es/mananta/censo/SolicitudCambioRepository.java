package es.mananta.censo;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import es.mananta.censo.api.EstadoSolicitud;
import jakarta.persistence.LockModeType;

/** Solicitudes de la entidad activa: todas las consultas pasan por el filtro común (ADR-0003). */
interface SolicitudCambioRepository extends JpaRepository<SolicitudCambioDatos, UUID> {

    Optional<SolicitudCambioDatos> findFirstByHermanoIdOrderByCreadaEnDesc(UUID hermanoId);

    boolean existsByHermanoIdAndEstado(UUID hermanoId, EstadoSolicitud estado);

    Page<SolicitudCambioDatos> findByEstado(EstadoSolicitud estado, Pageable pagina);

    long countByEstado(EstadoSolicitud estado);

    /** Bloquea la solicitud hasta el final de la transacción: dos resoluciones a la vez van una tras otra. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SolicitudCambioDatos s where s.id = :id")
    Optional<SolicitudCambioDatos> bloquear(@Param("id") UUID id);
}

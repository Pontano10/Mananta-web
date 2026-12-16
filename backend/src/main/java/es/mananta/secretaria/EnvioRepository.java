package es.mananta.secretaria;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

/** Envíos de la entidad activa (filtro común, ADR-0003). */
interface EnvioRepository extends JpaRepository<Envio, UUID> {

    /** Bloquea el envío: revocar y reenviar a la vez van uno tras otro. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Envio e where e.id = :id")
    Optional<Envio> bloquear(@Param("id") UUID id);
}

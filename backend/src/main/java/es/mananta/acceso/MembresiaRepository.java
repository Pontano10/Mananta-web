package es.mananta.acceso;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface MembresiaRepository extends JpaRepository<Membresia, UUID> {

    @Query("""
            select m.entidadId from Membresia m
            where m.usuarioId = :usuarioId and m.estado = es.mananta.acceso.EstadoMembresia.ACTIVA
            """)
    List<UUID> entidadesActivas(@Param("usuarioId") UUID usuarioId);

    boolean existsByUsuarioIdAndEntidadIdAndEstado(UUID usuarioId, UUID entidadId, EstadoMembresia estado);
}

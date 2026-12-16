package es.mananta.secretaria;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface EnvioDestinatarioRepository extends JpaRepository<EnvioDestinatario, UUID> {

    List<EnvioDestinatario> findByEnvioIdOrderByNumeroAscCreadoAsc(UUID envioId);

    Optional<EnvioDestinatario> findByIdAndEnvioId(UUID id, UUID envioId);

    /** Cuántos enlaces vigentes (sin revocar) tiene cada envío indicado. */
    @Query("""
            select d.envioId, count(d) from EnvioDestinatario d
             where d.envioId in :envios and d.reemplazadoPor is null group by d.envioId
            """)
    List<Object[]> contarPorEnvio(@Param("envios") Collection<UUID> envios);

    /**
     * Entidad y fila del enlace con ese hash, de cualquier entidad. Consulta nativa a propósito: aún no hay
     * entidad activa (la da el propio enlace) y solo devuelve esos dos identificadores.
     */
    @Query(nativeQuery = true, value = "SELECT CAST(entidad_id AS text), CAST(id AS text) FROM envio_destinatario WHERE token_hash = :hash")
    List<Object[]> localizar(@Param("hash") byte[] hash);
}

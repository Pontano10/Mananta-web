package es.mananta.secretaria;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface EnvioElementoRepository extends JpaRepository<EnvioElemento, UUID> {

    List<EnvioElemento> findByEnvioIdOrderByOrden(UUID envioId);

    List<EnvioElemento> findByEnvioIdInOrderByOrden(Collection<UUID> envios);
}

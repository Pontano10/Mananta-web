package es.mananta.secretaria;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface EnvioConvocatoriaRepository extends JpaRepository<EnvioConvocatoria, UUID> {

    List<EnvioConvocatoria> findByConvocatoriaIdAndTipo(UUID convocatoriaId, String tipo);
}

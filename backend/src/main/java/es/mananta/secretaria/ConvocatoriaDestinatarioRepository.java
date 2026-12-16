package es.mananta.secretaria;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface ConvocatoriaDestinatarioRepository extends JpaRepository<ConvocatoriaDestinatario, UUID> {

    List<ConvocatoriaDestinatario> findByConvocatoriaId(UUID convocatoriaId);
}

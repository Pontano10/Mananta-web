package es.mananta.secretaria;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface ConvocatoriaPuntoRepository extends JpaRepository<ConvocatoriaPunto, UUID> {

    List<ConvocatoriaPunto> findByConvocatoriaIdOrderByOrden(UUID convocatoriaId);
}

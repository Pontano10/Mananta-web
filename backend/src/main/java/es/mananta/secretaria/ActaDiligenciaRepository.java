package es.mananta.secretaria;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Diligencias de las actas de la entidad activa (S25). */
interface ActaDiligenciaRepository extends JpaRepository<ActaDiligencia, UUID> {

    List<ActaDiligencia> findByActaIdOrderByCreado(UUID actaId);
}

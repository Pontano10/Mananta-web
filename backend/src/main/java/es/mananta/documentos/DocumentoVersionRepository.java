package es.mananta.documentos;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface DocumentoVersionRepository extends JpaRepository<DocumentoVersion, UUID> {

    /** Versiones de un documento, de la más reciente (vigente) a la más antigua. */
    List<DocumentoVersion> findByDocumentoIdOrderByNumeroDesc(UUID documentoId);

    Optional<DocumentoVersion> findByIdAndDocumentoId(UUID id, UUID documentoId);

    long countByDocumentoId(UUID documentoId);

    /** Versión vigente (número más alto) de cada documento indicado. */
    @Query("""
            select v from DocumentoVersion v where v.documentoId in :documentos
              and v.numero = (select max(o.numero) from DocumentoVersion o where o.documentoId = v.documentoId)
            """)
    List<DocumentoVersion> vigentes(@Param("documentos") Collection<UUID> documentos);
}

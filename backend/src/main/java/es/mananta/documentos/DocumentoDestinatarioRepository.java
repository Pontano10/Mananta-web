package es.mananta.documentos;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface DocumentoDestinatarioRepository extends JpaRepository<DocumentoDestinatario, UUID> {

    List<DocumentoDestinatario> findByDocumentoId(UUID documentoId);
}

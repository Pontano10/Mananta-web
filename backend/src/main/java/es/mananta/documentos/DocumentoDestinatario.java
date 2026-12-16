package es.mananta.documentos;

import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Destinatario de un documento con visibilidad {@code SELECCION} (S23): un perfil o un hermano. */
@Entity
@Table(name = "documento_destinatario")
class DocumentoDestinatario extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "documento_id", nullable = false, updatable = false)
    private UUID documentoId;

    @Column(name = "perfil_id", updatable = false)
    private UUID perfilId;

    @Column(name = "hermano_id", updatable = false)
    private UUID hermanoId;

    protected DocumentoDestinatario() {
    }

    private DocumentoDestinatario(UUID documentoId, UUID perfilId, UUID hermanoId) {
        this.id = UUID.randomUUID();
        this.documentoId = documentoId;
        this.perfilId = perfilId;
        this.hermanoId = hermanoId;
    }

    static DocumentoDestinatario perfil(UUID documentoId, UUID perfilId) {
        return new DocumentoDestinatario(documentoId, perfilId, null);
    }

    static DocumentoDestinatario hermano(UUID documentoId, UUID hermanoId) {
        return new DocumentoDestinatario(documentoId, null, hermanoId);
    }

    UUID getPerfilId() {
        return perfilId;
    }

    UUID getHermanoId() {
        return hermanoId;
    }
}

package es.mananta.documentos;

import java.time.Instant;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Versión de un documento (S23): un fichero con su nota. La vigente es la de número más alto. */
@Entity
@Table(name = "documento_version")
class DocumentoVersion extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "documento_id", nullable = false, updatable = false)
    private UUID documentoId;

    @Column(nullable = false, updatable = false)
    private int numero;

    @Column(name = "fichero_id", nullable = false, updatable = false)
    private UUID ficheroId;

    @Column(updatable = false)
    private String nota;

    @Column(name = "subido_por", nullable = false, updatable = false)
    private UUID subidoPor;

    @Column(nullable = false, updatable = false)
    private Instant subido;

    protected DocumentoVersion() {
    }

    DocumentoVersion(UUID documentoId, int numero, UUID ficheroId, String nota, UUID subidoPor) {
        this.id = UUID.randomUUID();
        this.documentoId = documentoId;
        this.numero = numero;
        this.ficheroId = ficheroId;
        this.nota = nota;
        this.subidoPor = subidoPor;
        this.subido = Instant.now();
    }

    UUID getId() {
        return id;
    }

    UUID getDocumentoId() {
        return documentoId;
    }

    int getNumero() {
        return numero;
    }

    UUID getFicheroId() {
        return ficheroId;
    }

    String getNota() {
        return nota;
    }

    UUID getSubidoPor() {
        return subidoPor;
    }

    Instant getSubido() {
        return subido;
    }
}

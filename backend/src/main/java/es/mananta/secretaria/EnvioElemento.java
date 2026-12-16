package es.mananta.secretaria;

import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import es.mananta.secretaria.api.TipoElementoEnvio;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Elemento de un envío (S26): un acta aprobada o una versión concreta de un documento. La versión queda nula
 * si se borra (el elemento deja de estar disponible).
 */
@Entity
@Table(name = "envio_elemento")
class EnvioElemento extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "envio_id", nullable = false, updatable = false)
    private UUID envioId;

    @Column(nullable = false, updatable = false)
    private int orden;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private TipoElementoEnvio tipo;

    @Column(name = "acta_id", updatable = false)
    private UUID actaId;

    @Column(name = "documento_id", updatable = false)
    private UUID documentoId;

    @Column(name = "documento_version_id", insertable = true, updatable = false)
    private UUID documentoVersionId;

    @Column(nullable = false, updatable = false)
    private String titulo;

    protected EnvioElemento() {
    }

    static EnvioElemento acta(UUID envioId, int orden, UUID actaId, String titulo) {
        return new EnvioElemento(envioId, orden, TipoElementoEnvio.ACTA, actaId, null, null, titulo);
    }

    static EnvioElemento documento(UUID envioId, int orden, UUID documentoId, UUID versionId, String titulo) {
        return new EnvioElemento(envioId, orden, TipoElementoEnvio.DOCUMENTO, null, documentoId, versionId, titulo);
    }

    private EnvioElemento(UUID envioId, int orden, TipoElementoEnvio tipo, UUID actaId, UUID documentoId,
            UUID documentoVersionId, String titulo) {
        this.id = UUID.randomUUID();
        this.envioId = envioId;
        this.orden = orden;
        this.tipo = tipo;
        this.actaId = actaId;
        this.documentoId = documentoId;
        this.documentoVersionId = documentoVersionId;
        this.titulo = titulo;
    }

    /** Copia del elemento ya asignada a un envío (se pide el elemento sin envío mientras se valida). */
    EnvioElemento paraEnvio(UUID envioId) {
        return new EnvioElemento(envioId, orden, tipo, actaId, documentoId, documentoVersionId, titulo);
    }

    UUID getEnvioId() {
        return envioId;
    }

    int getOrden() {
        return orden;
    }

    TipoElementoEnvio getTipo() {
        return tipo;
    }

    UUID getActaId() {
        return actaId;
    }

    UUID getDocumentoId() {
        return documentoId;
    }

    UUID getDocumentoVersionId() {
        return documentoVersionId;
    }

    String getTitulo() {
        return titulo;
    }
}

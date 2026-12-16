package es.mananta.documentos;

import java.time.Instant;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import es.mananta.documentos.api.VisibilidadDocumento;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** Documento de la biblioteca (S23). Sus ficheros están en {@link DocumentoVersion}. */
@Entity
@Table(name = "documento")
class Documento extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "carpeta_id")
    private UUID carpetaId;

    @Column(nullable = false)
    private String titulo;

    private String descripcion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private VisibilidadDocumento visibilidad;

    @Column(name = "publicado_en")
    private Instant publicadoEn;

    /** Última publicación o última versión subida mientras estaba publicado. */
    @Column(name = "novedad_en")
    private Instant novedadEn;

    @Column(name = "creado_por", nullable = false, updatable = false)
    private UUID creadoPor;

    @Column(name = "actualizado_por", nullable = false)
    private UUID actualizadoPor;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    @Column(nullable = false)
    private Instant actualizado;

    @Version
    private long version;

    protected Documento() {
    }

    Documento(UUID autor) {
        this.id = UUID.randomUUID();
        this.visibilidad = VisibilidadDocumento.INTERNO;
        this.creadoPor = autor;
        this.actualizadoPor = autor;
        this.creado = Instant.now();
        this.actualizado = this.creado;
    }

    /**
     * Cambia los datos. Pasar de {@code INTERNO} a otra visibilidad es publicar en el portal y apunta la
     * fecha; volver a {@code INTERNO} lo retira.
     */
    void cambiar(String titulo, String descripcion, UUID carpetaId, VisibilidadDocumento nueva, UUID quien) {
        boolean publica = !visibilidad.enPortal() && nueva.enPortal();
        this.titulo = titulo;
        this.descripcion = descripcion;
        this.carpetaId = carpetaId;
        this.visibilidad = nueva;
        if (publica) {
            this.publicadoEn = Instant.now();
            this.novedadEn = this.publicadoEn;
        }
        if (!nueva.enPortal()) {
            this.publicadoEn = null;
            this.novedadEn = null;
        }
        tocar(quien);
    }

    void mover(UUID carpetaId, UUID quien) {
        this.carpetaId = carpetaId;
        tocar(quien);
    }

    /** Una versión nueva de un documento publicado es una novedad en el portal. */
    void nuevaVersion(UUID quien) {
        if (visibilidad.enPortal()) {
            this.novedadEn = Instant.now();
        }
        tocar(quien);
    }

    void tocar(UUID quien) {
        this.actualizadoPor = quien;
        this.actualizado = Instant.now();
    }

    UUID getId() {
        return id;
    }

    UUID getCarpetaId() {
        return carpetaId;
    }

    String getTitulo() {
        return titulo;
    }

    String getDescripcion() {
        return descripcion;
    }

    VisibilidadDocumento getVisibilidad() {
        return visibilidad;
    }

    Instant getPublicadoEn() {
        return publicadoEn;
    }

    Instant getNovedadEn() {
        return novedadEn;
    }

    Instant getCreado() {
        return creado;
    }

    Instant getActualizado() {
        return actualizado;
    }
}

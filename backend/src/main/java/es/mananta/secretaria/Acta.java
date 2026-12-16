package es.mananta.secretaria;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import es.mananta.secretaria.api.EstadoActa;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Acta de una convocatoria celebrada (S25). Aprobada es inmutable: el servicio lo impide y un trigger en la
 * base de datos también; solo cambia su PDF guardado al añadir una diligencia.
 */
@Entity
@Table(name = "acta")
class Acta extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "convocatoria_id", nullable = false, updatable = false)
    private UUID convocatoriaId;

    @Column(nullable = false)
    private String titulo;

    @Column(nullable = false)
    private String cuerpo;

    @Column(name = "incluir_asistentes", nullable = false)
    private boolean incluirAsistentes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoActa estado;

    @Column(nullable = false, updatable = false)
    private int anio;

    private Integer numero;

    @Column(name = "fecha_aprobacion")
    private LocalDate fechaAprobacion;

    @Column(name = "aprobada_en")
    private String aprobadaEn;

    @Column(name = "aprobada_por")
    private UUID aprobadaPor;

    @Column(name = "aprobada_momento")
    private Instant aprobadaMomento;

    @Column(name = "datos_reunion")
    private String datosReunion;

    @Column(name = "pdf_fichero_id")
    private UUID pdfFicheroId;

    @Column(name = "pdf_huella")
    private String pdfHuella;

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

    protected Acta() {
    }

    Acta(UUID convocatoriaId, int anio, String titulo, String cuerpo, UUID autor) {
        this.id = UUID.randomUUID();
        this.convocatoriaId = convocatoriaId;
        this.anio = anio;
        this.titulo = titulo;
        this.cuerpo = cuerpo;
        this.incluirAsistentes = true;
        this.estado = EstadoActa.BORRADOR;
        this.creadoPor = autor;
        this.actualizadoPor = autor;
        this.creado = Instant.now();
        this.actualizado = this.creado;
    }

    void cambiar(String titulo, String cuerpo, boolean incluirAsistentes, UUID quien) {
        exigirBorrador();
        this.titulo = titulo;
        this.cuerpo = cuerpo;
        this.incluirAsistentes = incluirAsistentes;
        tocar(quien);
    }

    void aprobar(int numero, LocalDate fecha, String aprobadaEn, String datosReunion, UUID pdfFicheroId,
            String pdfHuella, UUID quien) {
        exigirBorrador();
        this.estado = EstadoActa.APROBADA;
        this.numero = numero;
        this.fechaAprobacion = fecha;
        this.aprobadaEn = aprobadaEn;
        this.datosReunion = datosReunion;
        this.pdfFicheroId = pdfFicheroId;
        this.pdfHuella = pdfHuella;
        this.aprobadaPor = quien;
        this.aprobadaMomento = Instant.now();
        tocar(quien);
    }

    /** Nuevo PDF definitivo tras añadir una diligencia: lo único que cambia en un acta aprobada. */
    void cambiarPdf(UUID pdfFicheroId, String pdfHuella, UUID quien) {
        this.pdfFicheroId = pdfFicheroId;
        this.pdfHuella = pdfHuella;
        tocar(quien);
    }

    private void exigirBorrador() {
        if (estado != EstadoActa.BORRADOR) {
            throw new IllegalStateException("Un acta aprobada no se modifica");
        }
    }

    private void tocar(UUID quien) {
        this.actualizadoPor = quien;
        this.actualizado = Instant.now();
    }

    UUID getId() {
        return id;
    }

    UUID getConvocatoriaId() {
        return convocatoriaId;
    }

    String getTitulo() {
        return titulo;
    }

    String getCuerpo() {
        return cuerpo;
    }

    boolean isIncluirAsistentes() {
        return incluirAsistentes;
    }

    EstadoActa getEstado() {
        return estado;
    }

    boolean aprobada() {
        return estado == EstadoActa.APROBADA;
    }

    int getAnio() {
        return anio;
    }

    Integer getNumero() {
        return numero;
    }

    LocalDate getFechaAprobacion() {
        return fechaAprobacion;
    }

    String getAprobadaEn() {
        return aprobadaEn;
    }

    Instant getAprobadaMomento() {
        return aprobadaMomento;
    }

    String getDatosReunion() {
        return datosReunion;
    }

    UUID getPdfFicheroId() {
        return pdfFicheroId;
    }

    String getPdfHuella() {
        return pdfHuella;
    }

    Instant getCreado() {
        return creado;
    }

    Instant getActualizado() {
        return actualizado;
    }

    long getVersion() {
        return version;
    }
}

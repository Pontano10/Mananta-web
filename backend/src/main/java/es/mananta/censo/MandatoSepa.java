package es.mananta.censo;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import es.mananta.censo.api.EstadoMandato;
import es.mananta.censo.api.MandatoVista;
import es.mananta.censo.api.MotivoCancelacionMandato;
import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Mandato SEPA (esquema CORE) firmado por el titular de la cuenta de una ficha (S17). Guarda la huella
 * del IBAN con el que se registró para avisar si la cuenta cambia; nunca el IBAN.
 */
@Entity
@Table(name = "mandato_sepa")
class MandatoSepa extends EntidadScoped {

    static final String TIPO_CORE = "CORE";

    @Id
    private UUID id;

    @Column(name = "hermano_id", nullable = false, updatable = false)
    private UUID hermanoId;

    @Column(nullable = false)
    private String referencia;

    @Column(name = "fecha_firma", nullable = false)
    private LocalDate fechaFirma;

    @Column(nullable = false)
    private String tipo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoMandato estado;

    @Column(name = "iban_huella_firma", nullable = false)
    private String ibanHuellaFirma;

    @Column(name = "fecha_ultimo_cobro")
    private LocalDate fechaUltimoCobro;

    @Column(name = "fecha_cancelacion")
    private LocalDate fechaCancelacion;

    @Enumerated(EnumType.STRING)
    @Column(name = "motivo_cancelacion")
    private MotivoCancelacionMandato motivoCancelacion;

    private String observacion;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    @Column(name = "creado_por", updatable = false)
    private UUID creadoPor;

    @Column(nullable = false)
    private Instant actualizado;

    @Version
    private long version;

    protected MandatoSepa() {
    }

    MandatoSepa(UUID hermanoId, String referencia, LocalDate fechaFirma, String ibanHuella, String observacion,
            UUID creadoPor) {
        this.id = UUID.randomUUID();
        this.hermanoId = hermanoId;
        this.referencia = referencia;
        this.fechaFirma = fechaFirma;
        this.tipo = TIPO_CORE;
        this.estado = EstadoMandato.VIGENTE;
        this.ibanHuellaFirma = ibanHuella;
        this.observacion = observacion;
        this.creado = Instant.now();
        this.creadoPor = creadoPor;
        this.actualizado = this.creado;
    }

    UUID getId() {
        return id;
    }

    UUID getHermanoId() {
        return hermanoId;
    }

    String getReferencia() {
        return referencia;
    }

    LocalDate getFechaFirma() {
        return fechaFirma;
    }

    EstadoMandato getEstado() {
        return estado;
    }

    String getIbanHuellaFirma() {
        return ibanHuellaFirma;
    }

    LocalDate getFechaUltimoCobro() {
        return fechaUltimoCobro;
    }

    boolean vigente() {
        return estado == EstadoMandato.VIGENTE;
    }

    /** La referencia y la fecha solo se corrigen mientras está vigente y no se ha usado en ningún adeudo. */
    boolean editable() {
        return vigente() && fechaUltimoCobro == null;
    }

    void corregir(String referencia, LocalDate fechaFirma, String observacion) {
        this.referencia = referencia;
        this.fechaFirma = fechaFirma;
        this.observacion = observacion;
    }

    void cancelar(LocalDate fecha, MotivoCancelacionMandato motivo, String observacion) {
        this.estado = motivo == MotivoCancelacionMandato.CADUCIDAD ? EstadoMandato.CADUCADO : EstadoMandato.CANCELADO;
        this.fechaCancelacion = fecha;
        this.motivoCancelacion = motivo;
        if (observacion != null) {
            this.observacion = observacion;
        }
    }

    /** Anota un adeudo cobrado (S30): desde entonces el mandato ya no se puede corregir y los 36 meses empiezan de nuevo. */
    void anotarCobro(LocalDate fecha) {
        if (fechaUltimoCobro == null || fecha.isAfter(fechaUltimoCobro)) {
            this.fechaUltimoCobro = fecha;
        }
    }

    /** Fecha desde la que cuentan los 36 meses sin adeudos: el último cobro o, si no hay, la firma. */
    LocalDate inicioCaducidad() {
        return fechaUltimoCobro != null ? fechaUltimoCobro : fechaFirma;
    }

    @PreUpdate
    void alActualizar() {
        this.actualizado = Instant.now();
    }

    MandatoVista vista() {
        return new MandatoVista(id, referencia, fechaFirma, tipo, estado, fechaUltimoCobro, fechaCancelacion,
                motivoCancelacion, observacion, editable());
    }
}

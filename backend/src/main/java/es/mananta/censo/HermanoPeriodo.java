package es.mananta.censo;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import es.mananta.censo.api.MotivoBaja;
import es.mananta.censo.api.PeriodoHermano;
import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** Periodo de pertenencia de un hermano (S16): de un alta o reingreso a su baja, o abierto. */
@Entity
@Table(name = "hermano_periodo")
class HermanoPeriodo extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "hermano_id", nullable = false, updatable = false)
    private UUID hermanoId;

    @Column(name = "fecha_alta", nullable = false)
    private LocalDate fechaAlta;

    @Column(name = "fecha_baja")
    private LocalDate fechaBaja;

    @Enumerated(EnumType.STRING)
    @Column(name = "motivo_baja")
    private MotivoBaja motivoBaja;

    @Column(name = "observacion_baja")
    private String observacionBaja;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    @Column(nullable = false)
    private Instant actualizado;

    @Version
    private long version;

    protected HermanoPeriodo() {
    }

    HermanoPeriodo(UUID hermanoId, LocalDate fechaAlta) {
        this.id = UUID.randomUUID();
        this.hermanoId = hermanoId;
        this.fechaAlta = fechaAlta;
        this.creado = Instant.now();
        this.actualizado = this.creado;
    }

    void cerrar(LocalDate fecha, MotivoBaja motivo, String observacion) {
        this.fechaBaja = fecha;
        this.motivoBaja = motivo;
        this.observacionBaja = observacion;
        this.actualizado = Instant.now();
    }

    void cambiarAlta(LocalDate fecha) {
        this.fechaAlta = fecha;
        this.actualizado = Instant.now();
    }

    boolean abierto() {
        return fechaBaja == null;
    }

    UUID getId() {
        return id;
    }

    UUID getHermanoId() {
        return hermanoId;
    }

    LocalDate getFechaAlta() {
        return fechaAlta;
    }

    LocalDate getFechaBaja() {
        return fechaBaja;
    }

    MotivoBaja getMotivoBaja() {
        return motivoBaja;
    }

    String getObservacionBaja() {
        return observacionBaja;
    }

    CalculoAntiguedad.Tramo tramo() {
        return new CalculoAntiguedad.Tramo(fechaAlta, fechaBaja, motivoBaja);
    }

    PeriodoHermano vista() {
        return new PeriodoHermano(id, fechaAlta, fechaBaja, motivoBaja, observacionBaja);
    }
}

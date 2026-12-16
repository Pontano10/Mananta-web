package es.mananta.secretaria;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Envío de actas y documentos con enlace seguro (S26). Su id lo propone la SPA (idempotencia). */
@Entity
@Table(name = "envio")
class Envio extends EntidadScoped {

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private String asunto;

    @Column(updatable = false)
    private String mensaje;

    @Column(name = "dias_validez", nullable = false, updatable = false)
    private int diasValidez;

    @Column(name = "caduca_el", nullable = false, updatable = false)
    private LocalDate caducaEl;

    @Column(name = "revocado_en")
    private Instant revocadoEn;

    @Column(name = "revocado_por")
    private UUID revocadoPor;

    @Column(name = "creado_por", nullable = false, updatable = false)
    private UUID creadoPor;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    protected Envio() {
    }

    Envio(UUID id, String asunto, String mensaje, int diasValidez, LocalDate caducaEl, UUID creadoPor) {
        this.id = id;
        this.asunto = asunto;
        this.mensaje = mensaje;
        this.diasValidez = diasValidez;
        this.caducaEl = caducaEl;
        this.creadoPor = creadoPor;
        this.creado = Instant.now();
    }

    void revocar(UUID quien) {
        this.revocadoEn = Instant.now();
        this.revocadoPor = quien;
    }

    boolean revocado() {
        return revocadoEn != null;
    }

    UUID getId() {
        return id;
    }

    String getAsunto() {
        return asunto;
    }

    String getMensaje() {
        return mensaje;
    }

    int getDiasValidez() {
        return diasValidez;
    }

    LocalDate getCaducaEl() {
        return caducaEl;
    }

    Instant getRevocadoEn() {
        return revocadoEn;
    }

    UUID getCreadoPor() {
        return creadoPor;
    }

    Instant getCreado() {
        return creado;
    }
}

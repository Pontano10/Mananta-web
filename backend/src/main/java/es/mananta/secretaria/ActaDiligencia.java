package es.mananta.secretaria;

import java.time.Instant;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Diligencia de un acta aprobada (S25). No se cambia ni se borra (trigger en la base de datos). */
@Entity
@Table(name = "acta_diligencia")
class ActaDiligencia extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "acta_id", nullable = false, updatable = false)
    private UUID actaId;

    @Column(nullable = false, updatable = false)
    private String texto;

    @Column(name = "creado_por", nullable = false, updatable = false)
    private UUID creadoPor;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    protected ActaDiligencia() {
    }

    ActaDiligencia(UUID actaId, String texto, UUID autor) {
        this.id = UUID.randomUUID();
        this.actaId = actaId;
        this.texto = texto;
        this.creadoPor = autor;
        this.creado = Instant.now();
    }

    UUID getId() {
        return id;
    }

    String getTexto() {
        return texto;
    }

    Instant getCreado() {
        return creado;
    }
}

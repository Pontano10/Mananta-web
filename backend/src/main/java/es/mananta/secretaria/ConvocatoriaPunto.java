package es.mananta.secretaria;

import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Punto del orden del día (S24). */
@Entity
@Table(name = "convocatoria_punto")
class ConvocatoriaPunto extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "convocatoria_id", nullable = false, updatable = false)
    private UUID convocatoriaId;

    @Column(nullable = false, updatable = false)
    private int orden;

    @Column(nullable = false, updatable = false)
    private String texto;

    protected ConvocatoriaPunto() {
    }

    ConvocatoriaPunto(UUID convocatoriaId, int orden, String texto) {
        this.id = UUID.randomUUID();
        this.convocatoriaId = convocatoriaId;
        this.orden = orden;
        this.texto = texto;
    }

    String getTexto() {
        return texto;
    }
}

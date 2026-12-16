package es.mananta.secretaria;

import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Destinatario elegido de una convocatoria con destino {@code SELECCION} (S24): un perfil o un hermano. */
@Entity
@Table(name = "convocatoria_destinatario")
class ConvocatoriaDestinatario extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "convocatoria_id", nullable = false, updatable = false)
    private UUID convocatoriaId;

    @Column(name = "perfil_id", updatable = false)
    private UUID perfilId;

    @Column(name = "hermano_id", updatable = false)
    private UUID hermanoId;

    protected ConvocatoriaDestinatario() {
    }

    private ConvocatoriaDestinatario(UUID convocatoriaId, UUID perfilId, UUID hermanoId) {
        this.id = UUID.randomUUID();
        this.convocatoriaId = convocatoriaId;
        this.perfilId = perfilId;
        this.hermanoId = hermanoId;
    }

    static ConvocatoriaDestinatario perfil(UUID convocatoriaId, UUID perfilId) {
        return new ConvocatoriaDestinatario(convocatoriaId, perfilId, null);
    }

    static ConvocatoriaDestinatario hermano(UUID convocatoriaId, UUID hermanoId) {
        return new ConvocatoriaDestinatario(convocatoriaId, null, hermanoId);
    }

    UUID getPerfilId() {
        return perfilId;
    }

    UUID getHermanoId() {
        return hermanoId;
    }
}

package es.mananta.secretaria;

import java.time.Instant;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Correo de una convocatoria enviado a una dirección (S24). Solo la huella de la dirección; único por
 * convocatoria, huella y tipo de aviso.
 */
@Entity
@Table(name = "convocatoria_envio")
class EnvioConvocatoria extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "convocatoria_id", nullable = false, updatable = false)
    private UUID convocatoriaId;

    @Column(name = "convocado_id", nullable = false, updatable = false)
    private UUID convocadoId;

    @Column(name = "email_huella", nullable = false, updatable = false)
    private String emailHuella;

    @Column(nullable = false, updatable = false)
    private String tipo;

    @Column(name = "correo_saliente_id", updatable = false)
    private UUID correoSalienteId;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    protected EnvioConvocatoria() {
    }

    EnvioConvocatoria(UUID convocatoriaId, UUID convocadoId, String emailHuella, String tipo, UUID correoSalienteId) {
        this.id = UUID.randomUUID();
        this.convocatoriaId = convocatoriaId;
        this.convocadoId = convocadoId;
        this.emailHuella = emailHuella;
        this.tipo = tipo;
        this.correoSalienteId = correoSalienteId;
        this.creado = Instant.now();
    }

    String getEmailHuella() {
        return emailHuella;
    }

    Instant getCreado() {
        return creado;
    }
}

package es.mananta.secretaria;

import java.time.Instant;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Apertura de la página de un enlace o descarga de un elemento (S26). Sin IP: esa solo va a la auditoría. */
@Entity
@Table(name = "envio_acceso")
class EnvioAcceso extends EntidadScoped {

    static final String CONSULTA = "CONSULTA";
    static final String DESCARGA = "DESCARGA";

    @Id
    private UUID id;

    @Column(name = "destinatario_id", nullable = false, updatable = false)
    private UUID destinatarioId;

    @Column(nullable = false, updatable = false)
    private Instant instante;

    @Column(nullable = false, updatable = false)
    private String tipo;

    @Column(name = "elemento_orden", updatable = false)
    private Integer elementoOrden;

    protected EnvioAcceso() {
    }

    EnvioAcceso(UUID destinatarioId, String tipo, Integer elementoOrden) {
        this.id = UUID.randomUUID();
        this.destinatarioId = destinatarioId;
        this.instante = Instant.now();
        this.tipo = tipo;
        this.elementoOrden = elementoOrden;
    }
}

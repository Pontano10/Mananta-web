package es.mananta.comun.correo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Correo en la cola de salida (outbox). Se crea en la transacción del módulo que lo pide y lo envía
 * {@link EnvioCorreos}. El cuerpo se guarda ya renderizado, con la marca de la entidad de ese momento.
 */
@Entity
@Table(name = "correo_saliente")
class CorreoSaliente extends EntidadScoped {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, updatable = false)
    private String destinatario;

    @Column(name = "remitente_nombre", nullable = false, updatable = false)
    private String remitenteNombre;

    @Column(name = "responder_a", updatable = false)
    private String responderA;

    @Column(nullable = false, updatable = false)
    private String asunto;

    @Column(name = "cuerpo_html", nullable = false, updatable = false)
    private String cuerpoHtml;

    @Column(name = "cuerpo_texto", nullable = false, updatable = false)
    private String cuerpoTexto;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, updatable = false, columnDefinition = "uuid[]")
    private List<UUID> adjuntos;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoCorreo estado;

    @Column(nullable = false)
    private int intentos;

    @Column(name = "proximo_intento", nullable = false)
    private Instant proximoIntento;

    private String error;

    @Column(name = "id_mensaje")
    private String idMensaje;

    private Instant enviado;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    @Column(nullable = false)
    private Instant actualizado;

    protected CorreoSaliente() {
    }

    CorreoSaliente(String destinatario, String remitenteNombre, String responderA, String asunto, String cuerpoHtml,
            String cuerpoTexto, List<UUID> adjuntos) {
        Instant ahora = Instant.now();
        this.destinatario = destinatario;
        this.remitenteNombre = remitenteNombre;
        this.responderA = responderA;
        this.asunto = asunto;
        this.cuerpoHtml = cuerpoHtml;
        this.cuerpoTexto = cuerpoTexto;
        this.adjuntos = List.copyOf(adjuntos);
        this.estado = EstadoCorreo.PENDIENTE;
        this.proximoIntento = ahora;
        this.creado = ahora;
        this.actualizado = ahora;
    }

    UUID getId() {
        return id;
    }

    EstadoCorreo getEstado() {
        return estado;
    }
}

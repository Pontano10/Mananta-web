package es.mananta.secretaria;

import java.time.Instant;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import es.mananta.secretaria.api.Asistencia;
import es.mananta.secretaria.api.Confirmacion;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Persona convocada (S24), copiada al convocar: su ficha, su acceso o ambos, con el nombre de ese momento.
 */
@Entity
@Table(name = "convocatoria_convocado")
class Convocado extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "convocatoria_id", nullable = false, updatable = false)
    private UUID convocatoriaId;

    @Column(name = "hermano_id", updatable = false)
    private UUID hermanoId;

    @Column(name = "usuario_id")
    private UUID usuarioId;

    @Column(updatable = false)
    private Integer numero;

    @Column(nullable = false, updatable = false)
    private String nombre;

    @Enumerated(EnumType.STRING)
    private Confirmacion confirmacion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Asistencia asistencia;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    protected Convocado() {
    }

    Convocado(UUID convocatoriaId, UUID hermanoId, UUID usuarioId, Integer numero, String nombre) {
        this.id = UUID.randomUUID();
        this.convocatoriaId = convocatoriaId;
        this.hermanoId = hermanoId;
        this.usuarioId = usuarioId;
        this.numero = numero;
        this.nombre = nombre;
        this.asistencia = Asistencia.AUSENTE;
        this.creado = Instant.now();
    }

    void confirmar(Confirmacion confirmacion) {
        this.confirmacion = confirmacion;
    }

    void marcar(Asistencia asistencia) {
        this.asistencia = asistencia;
    }

    UUID getId() {
        return id;
    }

    UUID getConvocatoriaId() {
        return convocatoriaId;
    }

    UUID getHermanoId() {
        return hermanoId;
    }

    UUID getUsuarioId() {
        return usuarioId;
    }

    Integer getNumero() {
        return numero;
    }

    String getNombre() {
        return nombre;
    }

    Confirmacion getConfirmacion() {
        return confirmacion;
    }

    Asistencia getAsistencia() {
        return asistencia;
    }
}

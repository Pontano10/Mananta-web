package es.mananta.acceso;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import es.mananta.acceso.api.EnvioInvitacion;
import es.mananta.acceso.api.EstadoAcceso;
import es.mananta.acceso.api.InvitacionResumen;
import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Invitación de una persona a una entidad con los perfiles que tendrá (S09). Se vincula en su primer
 * login si su correo verificado coincide. Hace también de outbox de la llamada a auth-server
 * ({@link #operacion}); la tarea {@code EnvioInvitaciones} la ejecuta y reintenta con SQL directo.
 */
@Entity
@Table(name = "acceso_pendiente")
class AccesoPendiente extends EntidadScoped {

    /** Lo que falta por hacer en auth-server. */
    enum Operacion {
        INVITAR,
        ANULAR
    }

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private String email;

    @Column(updatable = false)
    private String nombre;

    @Column(name = "hermano_id", updatable = false)
    private UUID hermanoId;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, updatable = false, columnDefinition = "varchar(40)[]")
    private List<String> perfiles;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoAcceso estado;

    @Column(name = "invitacion_id", insertable = false, updatable = false)
    private String invitacionId;

    @Enumerated(EnumType.STRING)
    private Operacion operacion;

    @Column(insertable = false, updatable = false)
    private String error;

    @Column(name = "creado_por", nullable = false, updatable = false)
    private UUID creadoPor;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    @Column(nullable = false)
    private Instant actualizado;

    @Column(insertable = false, updatable = false)
    private Instant enviado;

    @Column(nullable = false, updatable = false)
    private Instant caduca;

    @Column(insertable = false, updatable = false)
    private Instant aceptado;

    protected AccesoPendiente() {
    }

    AccesoPendiente(String email, String nombre, UUID hermanoId, List<String> perfiles, UUID creadoPor,
            Instant caduca) {
        this.id = UUID.randomUUID();
        this.email = email;
        this.nombre = nombre;
        this.hermanoId = hermanoId;
        this.perfiles = List.copyOf(perfiles);
        this.estado = EstadoAcceso.PENDIENTE;
        this.operacion = Operacion.INVITAR;
        this.creadoPor = creadoPor;
        this.creado = Instant.now();
        this.actualizado = this.creado;
        this.caduca = caduca;
    }

    UUID getId() {
        return id;
    }

    String getEmail() {
        return email;
    }

    String getNombre() {
        return nombre;
    }

    UUID getHermanoId() {
        return hermanoId;
    }

    List<String> getPerfiles() {
        return perfiles;
    }

    EstadoAcceso getEstado() {
        return estado;
    }

    /**
     * Anula el acceso. Si la invitación ya está en auth-server, queda en cola su anulación; si aún no se
     * había enviado, ya no se envía.
     */
    void anular() {
        this.estado = EstadoAcceso.ANULADO;
        this.operacion = invitacionId != null ? Operacion.ANULAR : null;
        this.actualizado = Instant.now();
    }

    InvitacionResumen resumen() {
        return new InvitacionResumen(id, email, nombre, List.copyOf(perfiles), estado, envio(), error, creado, enviado,
                caduca, aceptado);
    }

    private EnvioInvitacion envio() {
        if (operacion == Operacion.INVITAR) {
            return EnvioInvitacion.ENVIANDO;
        }
        if (invitacionId != null) {
            return EnvioInvitacion.ENVIADA;
        }
        return error != null ? EnvioInvitacion.FALLIDA : EnvioInvitacion.NO_ENVIADA;
    }
}

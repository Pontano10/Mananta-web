package es.mananta.calendario;

import java.time.Instant;
import java.util.UUID;

import es.mananta.calendario.api.OrigenEvento;
import es.mananta.calendario.api.VisibilidadEvento;
import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** Evento del calendario (S22). Inicio y fin en UTC; se muestran en Europe/Madrid. */
@Entity
@Table(name = "evento")
class Evento extends EntidadScoped {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String titulo;

    @Column(name = "tipo_acto_id")
    private UUID tipoActoId;

    @Column(nullable = false)
    private Instant inicio;

    @Column(nullable = false)
    private Instant fin;

    @Column(name = "todo_el_dia", nullable = false)
    private boolean todoElDia;

    private String lugar;

    private String descripcion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private VisibilidadEvento visibilidad;

    @Column(nullable = false)
    private boolean cancelado;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private OrigenEvento origen;

    @Column(name = "origen_id", updatable = false)
    private UUID origenId;

    @Column(name = "creado_por", nullable = false, updatable = false)
    private UUID creadoPor;

    @Column(name = "actualizado_por", nullable = false)
    private UUID actualizadoPor;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    @Column(nullable = false)
    private Instant actualizado;

    @Version
    private long version;

    protected Evento() {
    }

    Evento(UUID autor) {
        this(autor, OrigenEvento.MANUAL, null);
    }

    /** Evento creado por otro módulo (S24): solo se cambia desde su origen. */
    Evento(UUID autor, OrigenEvento origen, UUID origenId) {
        this.id = UUID.randomUUID();
        this.origen = origen;
        this.origenId = origenId;
        this.visibilidad = VisibilidadEvento.TODOS;
        this.creadoPor = autor;
        this.actualizadoPor = autor;
        this.creado = Instant.now();
        this.actualizado = this.creado;
    }

    void cambiar(String titulo, UUID tipoActoId, Instant inicio, Instant fin, boolean todoElDia, String lugar,
            String descripcion, VisibilidadEvento visibilidad, UUID quien) {
        this.titulo = titulo;
        this.tipoActoId = tipoActoId;
        this.inicio = inicio;
        this.fin = fin;
        this.todoElDia = todoElDia;
        this.lugar = lugar;
        this.descripcion = descripcion;
        this.visibilidad = visibilidad;
        tocar(quien);
    }

    void cancelar(boolean cancelado, UUID quien) {
        this.cancelado = cancelado;
        tocar(quien);
    }

    private void tocar(UUID quien) {
        this.actualizadoPor = quien;
        this.actualizado = Instant.now();
    }

    UUID getId() {
        return id;
    }

    String getTitulo() {
        return titulo;
    }

    UUID getTipoActoId() {
        return tipoActoId;
    }

    Instant getInicio() {
        return inicio;
    }

    Instant getFin() {
        return fin;
    }

    boolean isTodoElDia() {
        return todoElDia;
    }

    String getLugar() {
        return lugar;
    }

    String getDescripcion() {
        return descripcion;
    }

    VisibilidadEvento getVisibilidad() {
        return visibilidad;
    }

    boolean isCancelado() {
        return cancelado;
    }

    OrigenEvento getOrigen() {
        return origen;
    }

    UUID getOrigenId() {
        return origenId;
    }
}

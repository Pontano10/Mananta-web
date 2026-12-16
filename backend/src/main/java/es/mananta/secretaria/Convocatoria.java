package es.mananta.secretaria;

import java.time.Instant;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import es.mananta.secretaria.api.DestinoConvocatoria;
import es.mananta.secretaria.api.EstadoConvocatoria;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** Convocatoria de una junta o asamblea (S24). Primera y segunda convocatoria en UTC. */
@Entity
@Table(name = "convocatoria")
class Convocatoria extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "tipo_acto_id", nullable = false)
    private UUID tipoActoId;

    @Column(nullable = false)
    private String titulo;

    @Column(nullable = false)
    private Instant primera;

    private Instant segunda;

    private String lugar;

    private String observaciones;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DestinoConvocatoria destino;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoConvocatoria estado;

    @Column(name = "quorum_primera")
    private Integer quorumPrimera;

    @Column(name = "quorum_segunda", nullable = false)
    private int quorumSegunda;

    @Column(name = "evento_id")
    private UUID eventoId;

    @Column(name = "avisos_cambio", nullable = false)
    private int avisosCambio;

    @Column(name = "convocada_en")
    private Instant convocadaEn;

    @Column(name = "celebrada_en")
    private Instant celebradaEn;

    @Column(name = "cancelada_en")
    private Instant canceladaEn;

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

    protected Convocatoria() {
    }

    Convocatoria(UUID autor) {
        this.id = UUID.randomUUID();
        this.estado = EstadoConvocatoria.BORRADOR;
        this.creadoPor = autor;
        this.actualizadoPor = autor;
        this.creado = Instant.now();
        this.actualizado = this.creado;
    }

    void cambiar(UUID tipoActoId, String titulo, DestinoConvocatoria destino, UUID quien) {
        this.tipoActoId = tipoActoId;
        this.titulo = titulo;
        this.destino = destino;
        tocar(quien);
    }

    void cambiarCita(Instant primera, Instant segunda, String lugar, String observaciones, UUID quien) {
        this.primera = primera;
        this.segunda = segunda;
        this.lugar = lugar;
        this.observaciones = observaciones;
        tocar(quien);
    }

    void convocar(UUID eventoId, UUID quien) {
        this.estado = EstadoConvocatoria.CONVOCADA;
        this.eventoId = eventoId;
        this.convocadaEn = Instant.now();
        tocar(quien);
    }

    void cancelar(UUID quien) {
        this.estado = EstadoConvocatoria.CANCELADA;
        this.canceladaEn = Instant.now();
        tocar(quien);
    }

    void cerrar(UUID quien) {
        this.estado = EstadoConvocatoria.CELEBRADA;
        this.celebradaEn = Instant.now();
        tocar(quien);
    }

    void reabrir(UUID quien) {
        this.estado = EstadoConvocatoria.CONVOCADA;
        this.celebradaEn = null;
        tocar(quien);
    }

    void cambiarQuorum(Integer primera, int segunda, UUID quien) {
        this.quorumPrimera = primera;
        this.quorumSegunda = segunda;
        tocar(quien);
    }

    /** Número del siguiente aviso de cambio (1, 2…). */
    int siguienteAvisoCambio() {
        this.avisosCambio++;
        return avisosCambio;
    }

    void tocar(UUID quien) {
        this.actualizadoPor = quien;
        this.actualizado = Instant.now();
    }

    UUID getId() {
        return id;
    }

    UUID getTipoActoId() {
        return tipoActoId;
    }

    String getTitulo() {
        return titulo;
    }

    Instant getPrimera() {
        return primera;
    }

    Instant getSegunda() {
        return segunda;
    }

    String getLugar() {
        return lugar;
    }

    String getObservaciones() {
        return observaciones;
    }

    DestinoConvocatoria getDestino() {
        return destino;
    }

    EstadoConvocatoria getEstado() {
        return estado;
    }

    Integer getQuorumPrimera() {
        return quorumPrimera;
    }

    int getQuorumSegunda() {
        return quorumSegunda;
    }

    UUID getEventoId() {
        return eventoId;
    }

    int getAvisosCambio() {
        return avisosCambio;
    }

    Instant getConvocadaEn() {
        return convocadaEn;
    }

    Instant getCelebradaEn() {
        return celebradaEn;
    }

    Instant getCanceladaEn() {
        return canceladaEn;
    }

    Instant getCreado() {
        return creado;
    }

    Instant getActualizado() {
        return actualizado;
    }
}

package es.mananta.tablon;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import es.mananta.tablon.api.DestinoAnuncio;
import es.mananta.tablon.api.EstadoAnuncio;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** Anuncio del tablón (S21). El cuerpo se guarda ya saneado. */
@Entity
@Table(name = "anuncio")
class Anuncio extends EntidadScoped {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String titulo;

    @Column(name = "cuerpo_html", nullable = false)
    private String cuerpoHtml;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DestinoAnuncio destino;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoAnuncio estado;

    @Column(name = "caduca_el")
    private LocalDate caducaEl;

    @Column(name = "publicado_en")
    private Instant publicadoEn;

    @Column(name = "aviso_enviado_en")
    private Instant avisoEnviadoEn;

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

    protected Anuncio() {
    }

    Anuncio(UUID autor) {
        this.id = UUID.randomUUID();
        this.estado = EstadoAnuncio.BORRADOR;
        this.creadoPor = autor;
        this.actualizadoPor = autor;
        this.creado = Instant.now();
        this.actualizado = this.creado;
    }

    void cambiar(String titulo, String cuerpoHtml, DestinoAnuncio destino, LocalDate caducaEl, UUID quien) {
        this.titulo = titulo;
        this.cuerpoHtml = cuerpoHtml;
        this.destino = destino;
        this.caducaEl = caducaEl;
        tocar(quien);
    }

    void publicar(UUID quien) {
        this.estado = EstadoAnuncio.PUBLICADO;
        this.publicadoEn = Instant.now();
        tocar(quien);
    }

    void retirar(UUID quien) {
        this.estado = EstadoAnuncio.RETIRADO;
        tocar(quien);
    }

    void marcarAvisoEnviado() {
        this.avisoEnviadoEn = Instant.now();
    }

    void tocar(UUID quien) {
        this.actualizadoPor = quien;
        this.actualizado = Instant.now();
    }

    /** La fecha de caducidad ya ha pasado ese día (visible hasta el final del día de caducidad). */
    boolean caducado(LocalDate hoy) {
        return caducaEl != null && caducaEl.isBefore(hoy);
    }

    UUID getId() {
        return id;
    }

    String getTitulo() {
        return titulo;
    }

    String getCuerpoHtml() {
        return cuerpoHtml;
    }

    DestinoAnuncio getDestino() {
        return destino;
    }

    EstadoAnuncio getEstado() {
        return estado;
    }

    LocalDate getCaducaEl() {
        return caducaEl;
    }

    Instant getPublicadoEn() {
        return publicadoEn;
    }

    Instant getAvisoEnviadoEn() {
        return avisoEnviadoEn;
    }

    Instant getCreado() {
        return creado;
    }

    Instant getActualizado() {
        return actualizado;
    }
}

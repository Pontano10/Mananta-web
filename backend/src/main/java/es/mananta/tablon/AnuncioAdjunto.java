package es.mananta.tablon;

import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Fichero adjunto a un anuncio (S21). */
@Entity
@Table(name = "anuncio_adjunto")
class AnuncioAdjunto extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "anuncio_id", nullable = false, updatable = false)
    private UUID anuncioId;

    @Column(name = "fichero_id", nullable = false, updatable = false)
    private UUID ficheroId;

    @Column(nullable = false)
    private int orden;

    protected AnuncioAdjunto() {
    }

    AnuncioAdjunto(UUID anuncioId, UUID ficheroId, int orden) {
        this.id = UUID.randomUUID();
        this.anuncioId = anuncioId;
        this.ficheroId = ficheroId;
        this.orden = orden;
    }

    UUID getAnuncioId() {
        return anuncioId;
    }

    UUID getFicheroId() {
        return ficheroId;
    }

    int getOrden() {
        return orden;
    }
}

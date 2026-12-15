package es.mananta.tablon;

import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Destinatario de un anuncio con destino {@code SELECCION} (S21): un perfil o un hermano. */
@Entity
@Table(name = "anuncio_destinatario")
class AnuncioDestinatario extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "anuncio_id", nullable = false, updatable = false)
    private UUID anuncioId;

    @Column(name = "perfil_id", updatable = false)
    private UUID perfilId;

    @Column(name = "hermano_id", updatable = false)
    private UUID hermanoId;

    protected AnuncioDestinatario() {
    }

    private AnuncioDestinatario(UUID anuncioId, UUID perfilId, UUID hermanoId) {
        this.id = UUID.randomUUID();
        this.anuncioId = anuncioId;
        this.perfilId = perfilId;
        this.hermanoId = hermanoId;
    }

    static AnuncioDestinatario perfil(UUID anuncioId, UUID perfilId) {
        return new AnuncioDestinatario(anuncioId, perfilId, null);
    }

    static AnuncioDestinatario hermano(UUID anuncioId, UUID hermanoId) {
        return new AnuncioDestinatario(anuncioId, null, hermanoId);
    }

    UUID getPerfilId() {
        return perfilId;
    }

    UUID getHermanoId() {
        return hermanoId;
    }
}

package es.mananta.tablon.api;

/** Publicar un anuncio (S21): con o sin aviso por correo. */
public record DatosPublicacion(Boolean avisar) {

    public boolean conAviso() {
        return Boolean.TRUE.equals(avisar);
    }
}

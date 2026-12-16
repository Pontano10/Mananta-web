package es.mananta.secretaria.api;

/** Cancelar una convocatoria (S24); con {@code avisar}, se envía un correo a los convocados. */
public record DatosCancelacion(Boolean avisar) {

    public boolean conAviso() {
        return Boolean.TRUE.equals(avisar);
    }
}

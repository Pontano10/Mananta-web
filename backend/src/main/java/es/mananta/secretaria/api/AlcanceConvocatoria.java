package es.mananta.secretaria.api;

/**
 * A cuántos llega una convocatoria (S24): personas convocadas, correos distintos, convocados sin correo y
 * correos que aún no la han recibido (lo que enviaría «Reenviar»).
 */
public record AlcanceConvocatoria(int convocados, int correos, int sinCorreo, int pendientes) {
}

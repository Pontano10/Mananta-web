package es.mananta.suscripcion.api;

/** El fichero SEPA de una remesa de Mananta, con el nombre propuesto para guardarlo (S39). */
public record FicheroRemesaCobro(byte[] contenido, String nombre, String referencia) {
}

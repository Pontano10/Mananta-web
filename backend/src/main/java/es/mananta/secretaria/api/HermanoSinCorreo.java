package es.mananta.secretaria.api;

/** Hermano de la selección que no recibirá el envío porque su ficha no tiene correo (S26). */
public record HermanoSinCorreo(int numero, String nombre) {
}

package es.mananta.suscripcion.api;

/**
 * Datos de Mananta como acreedor SEPA (S39). Del IBAN solo se dan sus cuatro últimos caracteres.
 *
 * @param completo si hay titular, IBAN e identificador: sin ellos no se generan remesas
 */
public record AcreedorMananta(String nombre, String ibanFinal, String identificador, boolean completo) {
}

package es.mananta.secretaria.api;

/** Correos que se han puesto en cola (S24). Cero si todos ya la habían recibido. */
public record ResultadoEnvio(int correos) {
}

package es.mananta.secretaria.api;

import java.util.List;

/** A cuántos hermanos llega un envío (S26): los activos elegidos, cuántos tienen correo y quiénes no. */
public record AlcanceEnvio(int hermanos, int conCorreo, List<HermanoSinCorreo> sinCorreo) {
}

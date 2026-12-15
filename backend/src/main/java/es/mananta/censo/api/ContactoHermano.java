package es.mananta.censo.api;

import java.util.UUID;

/** Hermano al que se puede escribir (S21): su nombre de pila y el correo de su ficha (o {@code null}). */
public record ContactoHermano(UUID id, String nombre, String email) {
}

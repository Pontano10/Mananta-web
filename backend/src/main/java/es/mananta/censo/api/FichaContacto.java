package es.mananta.censo.api;

import java.util.UUID;

/**
 * Hermano activo al que se convoca (S24): número, nombre completo para las listas, nombre de pila para el
 * saludo y correo de la ficha (o {@code null}). Sin datos sensibles.
 */
public record FichaContacto(UUID id, int numero, String nombreCompleto, String nombre, String email) {
}

package es.mananta.secretaria.api;

import jakarta.validation.constraints.NotNull;

/** «Asistiré» o «No asistiré» desde el portal (S24). */
public record DatosConfirmacion(@NotNull Confirmacion confirmacion) {
}

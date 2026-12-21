package es.mananta.suscripcion.api;

import java.util.UUID;

/** Plan que se asigna a una entidad (S38); nulo la deja sin plan. */
public record CambioPlan(UUID planId) {
}

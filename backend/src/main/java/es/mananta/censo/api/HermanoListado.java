package es.mananta.censo.api;

import java.time.LocalDate;
import java.util.UUID;

import es.mananta.acceso.api.EstadoAccesoHermano;

/** Fila del listado del censo: sin datos sensibles. */
public record HermanoListado(
        UUID id,
        int numero,
        String nombre,
        String apellido1,
        String apellido2,
        EstadoHermano estado,
        String email,
        EstadoAccesoHermano acceso,
        LocalDate fechaBaja,
        AntiguedadHermano antiguedad) {
}

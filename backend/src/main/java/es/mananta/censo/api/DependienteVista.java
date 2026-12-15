package es.mananta.censo.api;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Hermano del que soy pagador, visto desde el portal (S20). Datos reducidos: sin DNI, teléfono, dirección
 * ni cuenta.
 */
public record DependienteVista(
        UUID id,
        int numero,
        String nombre,
        String apellido1,
        String apellido2,
        LocalDate fechaNacimiento,
        LocalDate fechaAlta,
        AntiguedadHermano antiguedad,
        String categoria) {
}

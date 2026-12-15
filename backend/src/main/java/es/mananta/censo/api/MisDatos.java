package es.mananta.censo.api;

import java.time.LocalDate;

/**
 * Ficha propia vista desde el portal (S20). DNI e IBAN solo con sus 4 últimos caracteres; del mandato, solo
 * si hay uno vigente; del pagador, solo su nombre.
 */
public record MisDatos(
        int numero,
        String nombre,
        String apellido1,
        String apellido2,
        String dniFinal,
        LocalDate fechaNacimiento,
        LocalDate fechaAlta,
        AntiguedadHermano antiguedad,
        String categoria,
        String email,
        String telefono,
        String direccion,
        String codigoPostal,
        String localidad,
        String provincia,
        String ibanFinal,
        boolean mandatoVigente,
        PersonaPortal pagador) {
}

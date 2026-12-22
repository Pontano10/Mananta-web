package es.mananta.censo.api;

import java.util.UUID;

/**
 * Datos de la ficha de un hermano que necesita Donativos para darlo de alta como donante (S41): nombre, DNI y
 * domicilio, en claro. Solo para copiarlos; quien los pide no los registra en logs ni en la auditoría.
 */
public record DatosFiscalesHermano(UUID id, String nombre, String apellido1, String apellido2, String dni,
        String direccion, String codigoPostal, String localidad, String email) {
}

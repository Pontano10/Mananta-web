package es.mananta.donativos.api;

import java.util.UUID;

/**
 * Un donante. En las listas el NIF sale enmascarado (solo los cuatro últimos caracteres) y sin domicilio; en el
 * detalle, completo.
 */
public record DonanteVista(UUID id, UUID hermanoId, NaturalezaDonante naturaleza, String nombre, String apellido1,
        String apellido2, String nombreCompleto, String nif, String domicilio, String codigoPostal, String localidad,
        String correo, String nota, boolean archivado, long donativos, long version) {
}

package es.mananta.entidad.api;

/**
 * Datos editables de una entidad, ya validados y normalizados por quien llama (mayúsculas, sin
 * espacios en CIF, IBAN y acreedor SEPA). Los opcionales van a {@code null}.
 */
public record DatosEntidad(
        String nombre,
        String cif,
        String direccion,
        String localidad,
        String provincia,
        String codigoPostal,
        String telefono,
        String emailContacto,
        String colorPrimario,
        String colorSecundario,
        String iban,
        String acreedorSepa,
        int inicioEjercicioMes,
        int inicioEjercicioDia) {
}

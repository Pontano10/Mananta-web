package es.mananta.entidad;

/**
 * Datos que el Administrador puede cambiar (S10), ya validados y normalizados. El tipo, el nombre, el
 * CIF y el estado son del SuperAdmin y no están aquí.
 *
 * @param cambiarIban {@code false} deja el IBAN como está (el Administrador no lo ve en claro)
 * @param iban        IBAN nuevo; con {@code cambiarIban} y {@code null}, se quita
 */
record Configuracion(
        String direccion,
        String localidad,
        String provincia,
        String codigoPostal,
        String telefono,
        String emailContacto,
        String emailRespuesta,
        String colorPrimario,
        String colorSecundario,
        boolean cambiarIban,
        String iban,
        String acreedorSepa,
        int inicioEjercicioMes,
        int inicioEjercicioDia) {
}

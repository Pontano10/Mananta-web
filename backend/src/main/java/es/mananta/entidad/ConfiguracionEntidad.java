package es.mananta.entidad;

import java.util.List;

import es.mananta.entidad.api.ModuloOpcional;
import es.mananta.entidad.api.ReglaAntiguedad;
import es.mananta.entidad.api.TipoEntidad;

/**
 * Configuración de la entidad activa para su Administrador (S10). El IBAN nunca viaja en claro: solo
 * sus cuatro últimos caracteres.
 */
record ConfiguracionEntidad(
        TipoEntidad tipo,
        String nombre,
        String cif,
        String direccion,
        String localidad,
        String provincia,
        String codigoPostal,
        String telefono,
        String emailContacto,
        String emailRespuesta,
        String colorPrimario,
        String colorSecundario,
        String ibanFinal,
        String acreedorSepa,
        int inicioEjercicioMes,
        int inicioEjercicioDia,
        String nombreSede,
        String logoUrl,
        List<EstadoModulo> modulos,
        ReglaAntiguedad reglaAntiguedad) {

    record EstadoModulo(ModuloOpcional modulo, boolean activo) {
    }
}

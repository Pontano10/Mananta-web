package es.mananta.entidad;

import java.time.DateTimeException;
import java.time.MonthDay;

import es.mananta.comun.validacion.AcreedorSepa;
import es.mananta.comun.validacion.ColorAccesible;
import es.mananta.comun.validacion.Iban;
import es.mananta.comun.validacion.Identificadores;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Configuración que envía el Administrador (S10). No tiene tipo, nombre ni CIF: si llegan en la
 * petición se ignoran, porque solo los cambia el SuperAdmin.
 *
 * @param iban      IBAN nuevo; vacío o ausente deja el guardado tal cual
 * @param quitarIban {@code true} borra el IBAN guardado
 * @param nombreSede nombre propio de la sede (S11); vacío usa el del tipo («cuartel» o «casa hermandad»)
 */
record FormularioConfiguracion(
        @Size(max = 200) String direccion,
        @Size(max = 100) String localidad,
        @Size(max = 100) String provincia,
        @Pattern(regexp = "^$|^[0-9]{5}$", message = "El código postal tiene 5 cifras.") String codigoPostal,
        @Pattern(regexp = "^$|^\\+?[0-9 ]{9,20}$", message = "No es un teléfono válido.") String telefono,
        @Email @Size(max = 254) String emailContacto,
        @Email @Size(max = 254) String emailRespuesta,
        @ColorAccesible String colorPrimario,
        @ColorAccesible String colorSecundario,
        @Iban @Size(max = 50) String iban,
        Boolean quitarIban,
        @AcreedorSepa @Size(max = 40) String acreedorSepa,
        @Min(1) @Max(12) Integer inicioEjercicioMes,
        @Min(1) @Max(31) Integer inicioEjercicioDia,
        @Size(max = 60) String nombreSede) {

    @AssertTrue(message = "Ese día no existe en el mes elegido.")
    boolean isInicioEjercicioExiste() {
        int mes = inicioEjercicioMes == null ? 1 : inicioEjercicioMes;
        int dia = inicioEjercicioDia == null ? 1 : inicioEjercicioDia;
        if (mes < 1 || mes > 12 || dia < 1 || dia > 31) {
            return true;
        }
        try {
            MonthDay.of(mes, dia);
        } catch (DateTimeException e) {
            return false;
        }
        // El 29 de febrero no existe todos los años.
        return !(mes == 2 && dia == 29);
    }

    /** Valores normalizados: sin espacios sobrantes y con vacíos como {@code null}. */
    Configuracion configuracion() {
        String ibanNuevo = Identificadores.normalizar(iban);
        boolean quitar = Boolean.TRUE.equals(quitarIban);
        return new Configuracion(
                texto(direccion),
                texto(localidad),
                texto(provincia),
                texto(codigoPostal),
                texto(telefono),
                texto(emailContacto),
                texto(emailRespuesta),
                Identificadores.normalizarColor(colorPrimario),
                Identificadores.normalizarColor(colorSecundario),
                quitar || ibanNuevo != null,
                quitar ? null : ibanNuevo,
                Identificadores.normalizar(acreedorSepa),
                inicioEjercicioMes == null ? 1 : inicioEjercicioMes,
                inicioEjercicioDia == null ? 1 : inicioEjercicioDia,
                texto(nombreSede) == null ? null : texto(nombreSede).replaceAll("\\s+", " "));
    }

    private static String texto(String valor) {
        return valor == null || valor.isBlank() ? null : valor.strip();
    }
}

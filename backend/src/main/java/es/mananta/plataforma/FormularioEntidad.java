package es.mananta.plataforma;

import java.time.DateTimeException;
import java.time.MonthDay;

import es.mananta.comun.validacion.AcreedorSepa;
import es.mananta.comun.validacion.ColorAccesible;
import es.mananta.comun.validacion.Iban;
import es.mananta.comun.validacion.Identificadores;
import es.mananta.comun.validacion.Nif;
import es.mananta.entidad.api.DatosEntidad;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Datos de una entidad tal como llegan del formulario de alta o edición. */
record FormularioEntidad(
        @NotBlank @Size(max = 200) String nombre,
        @Nif @Size(max = 20) String cif,
        @Size(max = 200) String direccion,
        @Size(max = 100) String localidad,
        @Size(max = 100) String provincia,
        @Pattern(regexp = "^$|^[0-9]{5}$", message = "El código postal tiene 5 cifras.") String codigoPostal,
        @Pattern(regexp = "^$|^\\+?[0-9 ]{9,20}$", message = "No es un teléfono válido.") String telefono,
        @Email @Size(max = 254) String emailContacto,
        @ColorAccesible String colorPrimario,
        @ColorAccesible String colorSecundario,
        @Iban @Size(max = 50) String iban,
        @AcreedorSepa @Size(max = 40) String acreedorSepa,
        @Min(1) @Max(12) Integer inicioEjercicioMes,
        @Min(1) @Max(31) Integer inicioEjercicioDia) {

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

    @AssertTrue(message = "El identificador de acreedor SEPA debe llevar el CIF de la entidad.")
    boolean isAcreedorCoincideConCif() {
        String acreedor = Identificadores.normalizar(acreedorSepa);
        String nif = Identificadores.normalizar(cif);
        if (acreedor == null || nif == null || !Identificadores.esAcreedorSepaValido(acreedor)) {
            return true;
        }
        return acreedor.substring(7).equals(nif);
    }

    /** Valores normalizados para guardar: sin espacios sobrantes y con vacíos como {@code null}. */
    DatosEntidad datos() {
        return new DatosEntidad(
                nombre.strip(),
                Identificadores.normalizar(cif),
                texto(direccion),
                texto(localidad),
                texto(provincia),
                texto(codigoPostal),
                texto(telefono),
                texto(emailContacto),
                Identificadores.normalizarColor(colorPrimario),
                Identificadores.normalizarColor(colorSecundario),
                Identificadores.normalizar(iban),
                Identificadores.normalizar(acreedorSepa),
                inicioEjercicioMes == null ? 1 : inicioEjercicioMes,
                inicioEjercicioDia == null ? 1 : inicioEjercicioDia);
    }

    private static String texto(String valor) {
        return valor == null || valor.isBlank() ? null : valor.strip();
    }
}

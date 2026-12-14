package es.mananta.plataforma;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import es.mananta.entidad.api.DatosEntidad;

class FormularioEntidadTest {

    private static FormularioEntidad formulario(String cif, String acreedor, Integer mes, Integer dia) {
        return new FormularioEntidad(" Corporación  ", cif, " ", null, null, "", null, null, "#1f4e79", null,
                "es91 2100 0418 4502 0005 1332", acreedor, mes, dia);
    }

    @Test
    void normalizaLosDatos() {
        DatosEntidad datos = formulario("g12345674", null, null, null).datos();

        assertThat(datos.nombre()).isEqualTo("Corporación");
        assertThat(datos.cif()).isEqualTo("G12345674");
        assertThat(datos.direccion()).isNull();
        assertThat(datos.codigoPostal()).isNull();
        assertThat(datos.colorPrimario()).isEqualTo("#1F4E79");
        assertThat(datos.iban()).isEqualTo("ES9121000418450200051332");
        assertThat(datos.inicioEjercicioMes()).isEqualTo(1);
        assertThat(datos.inicioEjercicioDia()).isEqualTo(1);
    }

    @Test
    void inicioDeEjercicioTieneQueExistir() {
        assertThat(formulario(null, null, 9, 1).isInicioEjercicioExiste()).isTrue();
        assertThat(formulario(null, null, 4, 31).isInicioEjercicioExiste()).isFalse();
        assertThat(formulario(null, null, 2, 29).isInicioEjercicioExiste()).isFalse();
        assertThat(formulario(null, null, null, null).isInicioEjercicioExiste()).isTrue();
    }

    @Test
    void elAcreedorSepaLlevaElCifDeLaEntidad() {
        assertThat(formulario("G12345674", "ES37000G12345674", 1, 1).isAcreedorCoincideConCif()).isTrue();
        assertThat(formulario("G76543214", "ES37000G12345674", 1, 1).isAcreedorCoincideConCif()).isFalse();
        assertThat(formulario(null, "ES37000G12345674", 1, 1).isAcreedorCoincideConCif()).isTrue();
    }
}

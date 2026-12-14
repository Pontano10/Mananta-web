package es.mananta.plataforma;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import es.mananta.entidad.api.DatosEntidad;

class GestionEntidadesTest {

    private static DatosEntidad datos(String nombre, String iban, int mes) {
        return new DatosEntidad(nombre, null, null, null, null, null, null, null, null, null, iban, null, mes, 1);
    }

    @Test
    void soloDevuelveLosNombresDeLosCamposCambiados() {
        assertThat(GestionEntidades.camposCambiados(datos("A", "X", 1), datos("B", "Y", 9)))
                .containsExactly("nombre", "iban", "inicioEjercicio");
        assertThat(GestionEntidades.camposCambiados(datos("A", null, 1), datos("A", null, 1))).isEmpty();
    }
}

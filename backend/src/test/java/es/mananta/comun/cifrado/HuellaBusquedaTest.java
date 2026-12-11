package es.mananta.comun.cifrado;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class HuellaBusquedaTest {

    private final HuellaBusqueda huellas = huellas(CifradorTest.clave());

    @Test
    void normalizaElDocumentoAntesDeCalcular() {
        assertThat(huellas.dni(" 12.345.678-z ")).isEqualTo(huellas.dni("12345678Z")).hasSize(64)
                .doesNotContain("12345678");
        assertThat(huellas.dni("12345678Y")).isNotEqualTo(huellas.dni("12345678Z"));
        assertThat(huellas.dni(null)).isNull();
    }

    @Test
    void elAmbitoSeparaTiposDeDato() {
        assertThat(huellas.huella("dni", "X")).isNotEqualTo(huellas.huella("iban", "X"));
        // El separador impide que «ab»+«c» y «a»+«bc» coincidan.
        assertThat(huellas.huella("ab", "c")).isNotEqualTo(huellas.huella("a", "bc"));
    }

    @Test
    void conOtraClaveLaHuellaCambia() {
        assertThat(huellas(CifradorTest.clave()).dni("12345678Z")).isNotEqualTo(huellas.dni("12345678Z"));
    }

    @Test
    void sinClaveNoCalcula() {
        assertThatThrownBy(() -> huellas(null).dni("12345678Z")).hasMessageContaining("MANANTA_CLAVE_HUELLA");
    }

    private static HuellaBusqueda huellas(String clave) {
        return new HuellaBusqueda(new PropiedadesCifrado(null, null, clave));
    }
}

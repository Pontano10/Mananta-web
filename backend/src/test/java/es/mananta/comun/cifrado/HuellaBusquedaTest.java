package es.mananta.comun.cifrado;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

/** Huella HMAC-SHA256 para buscar sin descifrar (S06, ADR-0006). Datos inventados. */
class HuellaBusquedaTest {

    static final String CLAVE_CIFRADO = CifradorTest.clave();
    static final String CLAVE_HUELLA = CifradorTest.clave();

    static HuellaBusqueda huella(String claveHuella) {
        PropiedadesCifrado propiedades = new PropiedadesCifrado("1:" + CLAVE_CIFRADO, null, claveHuella);
        return new HuellaBusqueda(propiedades, new Cifrador(propiedades));
    }

    @Test
    void elMismoDocumentoNormalizadoDaLaMismaHuella() {
        HuellaBusqueda huella = huella(CLAVE_HUELLA);

        String una = huella.deDocumento("12345678Z");

        assertThat(una).hasSize(64).matches("[0-9a-f]+").doesNotContain("12345678");
        assertThat(huella.deDocumento(" 12.345.678-z ")).isEqualTo(una);
        assertThat(huella.deDocumento("87654321X")).isNotEqualTo(una);
        assertThat(huella.deDocumento(null)).isNull();
    }

    @Test
    void otraClaveDaOtraHuella() {
        assertThat(huella(CLAVE_HUELLA).de("X1234567L")).isNotEqualTo(huella(CifradorTest.clave()).de("X1234567L"));
    }

    @Test
    void normalizaQuitandoSeparadoresYEnMayusculas() {
        assertThat(HuellaBusqueda.normalizarDocumento("x-1234567.l ")).isEqualTo("X1234567L");
    }

    @Test
    void laClaveDeHuellaEsObligatoriaParaCalcularYDistintaDeLasDeCifrado() {
        assertThatThrownBy(() -> huella(null).de("12345678Z")).hasMessageContaining("MANANTA_CLAVE_HUELLA");
        assertThatThrownBy(() -> huella(CLAVE_CIFRADO)).hasMessageContaining("distinta");
        assertThatThrownBy(() -> huella(Base64.getEncoder().encodeToString(new byte[16])))
                .hasMessageContaining("32 bytes");
        assertThatThrownBy(() -> huella("%%%")).hasMessageContaining("Base64");
    }
}

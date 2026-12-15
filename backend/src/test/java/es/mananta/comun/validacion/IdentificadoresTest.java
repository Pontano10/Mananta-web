package es.mananta.comun.validacion;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Identificadores inventados o de ejemplo público, nunca de personas reales. */
class IdentificadoresTest {

    @ParameterizedTest
    @ValueSource(strings = {"12345678Z", "12345678z", " 12345678-Z ", "X1234567L", "G12345674", "R1234567D",
        "B76543214"})
    void nifValidos(String nif) {
        assertThat(Identificadores.esNifValido(nif)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"12345678A", "X1234567A", "G12345675", "R12345674", "B7654321D", "Z12", "", "G1234567"})
    void nifNoValidos(String nif) {
        assertThat(Identificadores.esNifValido(nif)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"12345678Z", "12.345.678-z", "x1234567l", "Y 1234567 X"})
    void dniONieValidos(String documento) {
        assertThat(Identificadores.esDniONieValido(documento)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"12345678A", "G12345674", "B76543214", "...", ""})
    void dniONieNoValidosNiCif(String documento) {
        assertThat(Identificadores.esDniONieValido(documento)).isFalse();
    }

    @Test
    void normalizarDocumentoQuitaPuntosEspaciosYGuiones() {
        assertThat(Identificadores.normalizarDocumento(" 12.345.678-z ")).isEqualTo("12345678Z");
        assertThat(Identificadores.normalizarDocumento(" . ")).isNull();
        assertThat(Identificadores.normalizarDocumento(null)).isNull();
    }

    @Test
    void nifNuloNoEsValido() {
        assertThat(Identificadores.esNifValido(null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ES9121000418450200051332", "es91 2100 0418 4502 0005 1332", "GB82WEST12345698765432",
        "DE89370400440532013000"})
    void ibanValidos(String iban) {
        assertThat(Identificadores.esIbanValido(iban)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ES9221000418450200051332", "ES912100041845020005133", "XX00", "ES91-ABC",
        "GB82WEST1234569876543"})
    void ibanNoValidos(String iban) {
        assertThat(Identificadores.esIbanValido(iban)).isFalse();
    }

    @Test
    void acreedorSepaValidoYCalculado() {
        assertThat(Identificadores.acreedorSepaDe("G12345674", "000")).isEqualTo("ES37000G12345674");
        assertThat(Identificadores.esAcreedorSepaValido("ES37000G12345674")).isTrue();
        assertThat(Identificadores.esAcreedorSepaValido("es37 001 g12345674")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ES38000G12345674", "ES37000G12345675", "FR37000G12345674", "ES37000G1234567", ""})
    void acreedorSepaNoValidos(String id) {
        assertThat(Identificadores.esAcreedorSepaValido(id)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"#1F4E79", "#1f4e79", "#000000", "#767676", "#8B0000"})
    void coloresConContrasteSuficiente(String color) {
        assertThat(Identificadores.esColorAccesible(color)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"#FFFF00", "#777777", "#FFFFFF", "1F4E79", "#1F4E7", "#GGGGGG", "red", " "})
    void coloresNoValidos(String color) {
        assertThat(Identificadores.esColorAccesible(color)).isFalse();
    }

    @Test
    void contrasteConBlancoSegunWcag() {
        assertThat(Identificadores.contrasteConBlanco("#000000")).isCloseTo(21.0, org.assertj.core.data.Offset.offset(0.01));
        assertThat(Identificadores.contrasteConBlanco("#FFFFFF")).isCloseTo(1.0, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void normalizarQuitaEspaciosYGuionesYPasaAMayusculas() {
        assertThat(Identificadores.normalizar(" es91 2100-0418 ")).isEqualTo("ES9121000418");
        assertThat(Identificadores.normalizar("   ")).isNull();
        assertThat(Identificadores.normalizar(null)).isNull();
    }

    @Test
    void lasAnotacionesAceptanVacioYDelegan() {
        assertThat(new Nif.Validador().isValid(null, null)).isTrue();
        assertThat(new Nif.Validador().isValid("", null)).isTrue();
        assertThat(new Nif.Validador().isValid("12345678A", null)).isFalse();
        assertThat(new Iban.Validador().isValid("ES9121000418450200051332", null)).isTrue();
        assertThat(new AcreedorSepa.Validador().isValid("ES38000G12345674", null)).isFalse();
        assertThat(new ColorAccesible.Validador().isValid("#FFFF00", null)).isFalse();
    }
}

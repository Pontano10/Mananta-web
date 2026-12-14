package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Código interno de un cargo nuevo a partir de su nombre (S11). */
class CodigoCargoTest {

    @Test
    void quitaTildesYSignos() {
        assertThat(PerfilService.codigoDe("Vicepresidencia 3.ª")).isEqualTo("VICEPRESIDENCIA_3_A");
        assertThat(PerfilService.codigoDe("  Camarería  ")).isEqualTo("CAMARERIA");
        assertThat(PerfilService.codigoDe("Diputado de Cruz-Guía")).isEqualTo("DIPUTADO_DE_CRUZ_GUIA");
    }

    @Test
    void siempreEmpiezaPorLetraYCabeConSufijo() {
        assertThat(PerfilService.codigoDe("1.º vocal")).isEqualTo("CARGO_1_O_VOCAL");
        assertThat(PerfilService.codigoDe("¿?")).isEqualTo("CARGO");
        String largo = PerfilService.codigoDe("Responsable de ".repeat(10));
        assertThat(largo).hasSizeLessThanOrEqualTo(36).doesNotEndWith("_").matches("^[A-Z][A-Z0-9_]*$");
    }
}

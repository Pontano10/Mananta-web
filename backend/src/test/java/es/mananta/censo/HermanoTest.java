package es.mananta.censo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class HermanoTest {

    @Test
    void elNombreParaBuscarNoTieneTildesNiMayusculasNiEspaciosDobles() {
        assertThat(Hermano.paraBuscar("  José   MARÍA Núñez  ")).isEqualTo("jose maria nunez");
        assertThat(Hermano.paraBuscar("Ñoño Güell")).isEqualTo("nono guell");
    }

    @Test
    void elIbanSoloSeMuestraPorSusCuatroUltimos() {
        Hermano hermano = new Hermano(1, LocalDate.of(2026, 1, 1), UUID.randomUUID());
        assertThat(hermano.ibanFinal()).isNull();

        hermano.setIban("ES9121000418450200051332");

        assertThat(hermano.ibanFinal()).isEqualTo("1332");
    }
}

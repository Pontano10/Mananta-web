package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RemesasServiceTest {

    @Test
    void elNumeroDeReciboLlevaEjercicioYSeisCifras() {
        assertThat(RemesasService.numeroRecibo(2026, 123)).isEqualTo("2026/000123");
    }
}

package es.mananta.secretaria;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import es.mananta.secretaria.api.QuorumVista;
import es.mananta.secretaria.api.ResultadoQuorum;

class CalculoQuorumTest {

    @Test
    void mitadMasUnoConConvocadosParesEImpares() {
        assertThat(CalculoQuorum.requeridos(40, null)).isEqualTo(21);
        assertThat(CalculoQuorum.requeridos(41, null)).isEqualTo(21);
        assertThat(CalculoQuorum.requeridos(1, null)).isEqualTo(1);
    }

    @Test
    void elPorcentajeSeRedondeaHaciaArriba() {
        assertThat(CalculoQuorum.requeridos(40, 33)).isEqualTo(14);
        assertThat(CalculoQuorum.requeridos(41, 50)).isEqualTo(21);
        assertThat(CalculoQuorum.requeridos(40, 0)).isZero();
        assertThat(CalculoQuorum.requeridos(40, 100)).isEqualTo(40);
    }

    @Test
    void enSegundaSinMinimoBastaUnaPersonaYSinSegundaNoHayQuorum() {
        QuorumVista conSegunda = CalculoQuorum.calcular(40, 1, 0, null, 0, true);
        assertThat(conSegunda.resultado()).isEqualTo(ResultadoQuorum.SEGUNDA);
        assertThat(conSegunda.requeridosSegunda()).isEqualTo(1);
        assertThat(CalculoQuorum.calcular(40, 0, 3, null, 0, true).resultado()).isEqualTo(ResultadoQuorum.SIN_QUORUM);
        QuorumVista sinSegunda = CalculoQuorum.calcular(40, 20, 0, null, 0, false);
        assertThat(sinSegunda.resultado()).isEqualTo(ResultadoQuorum.SIN_QUORUM);
        assertThat(sinSegunda.requeridosSegunda()).isNull();
        assertThat(CalculoQuorum.calcular(40, 21, 0, null, 0, false).resultado()).isEqualTo(ResultadoQuorum.PRIMERA);
    }
}

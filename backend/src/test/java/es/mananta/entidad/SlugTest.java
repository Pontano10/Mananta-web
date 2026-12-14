package es.mananta.entidad;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SlugTest {

    @Test
    void quitaTildesYSignos() {
        assertThat(EntidadService.slug("Cofradía de la Humildad")).isEqualTo("cofradia-de-la-humildad");
        assertThat(EntidadService.slug("  Corporación «Los Ataos», 1.ª  ")).isEqualTo("corporacion-los-ataos-1-a");
        assertThat(EntidadService.slug("Señor ÁÉÍÓÚ ñ")).isEqualTo("senor-aeiou-n");
    }

    @Test
    void sinLetrasNiNumerosQuedaUnValorPorDefecto() {
        assertThat(EntidadService.slug("«»!!")).isEqualTo("entidad");
    }

    @Test
    void cumpleElFormatoDeLaBaseYSeRecorta() {
        String largo = EntidadService.slug("a ".repeat(200));
        assertThat(largo).hasSizeLessThanOrEqualTo(80).matches("^[a-z0-9]+(-[a-z0-9]+)*$");
    }
}

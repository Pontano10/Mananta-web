package es.mananta.comun.sepa;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Juego de caracteres SEPA conservador (S30, pendiente de confirmar con el banco). */
class CaracteresSepaTest {

    @Test
    void transliteraTildesEnesYCedillasYQuitaLoQueNoAdmite() {
        assertThat(CaracteresSepa.texto("José Núñez Güell & Muñoz", 70)).isEqualTo("Jose Nunez Guell Y Munoz");
        assertThat(CaracteresSepa.texto("Cofradía Nº 3ª «Ntra. Sra.» – 25 €", 70)).isEqualTo("Cofradia N 3 Ntra. Sra. 25");
        assertThat(CaracteresSepa.texto("Françoise O'Neill (hija) 1/2 + ?:,", 70)).isEqualTo("Francoise O'Neill (hija) 1/2 + ?:,");
        assertThat(CaracteresSepa.texto("ÁÉÍÓÚÜÑÇ", 70)).isEqualTo("AEIOUUNC");
        assertThat(CaracteresSepa.texto("  tab\tsalto\nfin  ", 70)).isEqualTo("tab salto fin");
        assertThat(CaracteresSepa.texto(null, 70)).isEmpty();
    }

    @Test
    void recortaALaLongitudDelCampo() {
        assertThat(CaracteresSepa.texto("a".repeat(80), 70)).hasSize(70);
        assertThat(CaracteresSepa.texto("abc def", 4)).isEqualTo("abc");
    }

    @Test
    void identificadoresSinEspaciosNiBarrasAlBordeNiDobles() {
        assertThat(CaracteresSepa.esIdentificador("H000012-01")).isTrue();
        assertThat(CaracteresSepa.esIdentificador("REM-2026-0001-00001")).isTrue();
        assertThat(CaracteresSepa.esIdentificador("A/B?C:D(E).F,G'H+I")).isTrue();
        assertThat(CaracteresSepa.esIdentificador("CON ESPACIO")).isFalse();
        assertThat(CaracteresSepa.esIdentificador("/INICIO")).isFalse();
        assertThat(CaracteresSepa.esIdentificador("FIN/")).isFalse();
        assertThat(CaracteresSepa.esIdentificador("A//B")).isFalse();
        assertThat(CaracteresSepa.esIdentificador("minusculas")).isFalse();
        assertThat(CaracteresSepa.esIdentificador("ÑANDU")).isFalse();
        assertThat(CaracteresSepa.esIdentificador("X".repeat(36))).isFalse();
        assertThat(CaracteresSepa.esIdentificador("")).isFalse();
        assertThat(CaracteresSepa.esIdentificador(null)).isFalse();
    }

    @Test
    void identificadorAPartirDeTexto() {
        assertThat(CaracteresSepa.identificador("/ref ñu//2/", 35)).isEqualTo("REFNU/2");
    }
}

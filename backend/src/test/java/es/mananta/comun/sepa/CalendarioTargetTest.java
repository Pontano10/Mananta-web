package es.mananta.comun.sepa;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

/** Días hábiles TARGET para la fecha de cobro de las remesas (S30). */
class CalendarioTargetTest {

    @Test
    void pascuaDeVariosAnios() {
        assertThat(CalendarioTarget.domingoDePascua(2024)).isEqualTo(LocalDate.of(2024, 3, 31));
        assertThat(CalendarioTarget.domingoDePascua(2025)).isEqualTo(LocalDate.of(2025, 4, 20));
        assertThat(CalendarioTarget.domingoDePascua(2026)).isEqualTo(LocalDate.of(2026, 4, 5));
        assertThat(CalendarioTarget.domingoDePascua(2027)).isEqualTo(LocalDate.of(2027, 3, 28));
        assertThat(CalendarioTarget.domingoDePascua(2038)).isEqualTo(LocalDate.of(2038, 4, 25));
    }

    @Test
    void festivosYFinesDeSemanaNoSonHabiles() {
        assertThat(CalendarioTarget.esHabil(LocalDate.of(2026, 4, 3))).as("Viernes Santo").isFalse();
        assertThat(CalendarioTarget.esHabil(LocalDate.of(2026, 4, 6))).as("Lunes de Pascua").isFalse();
        assertThat(CalendarioTarget.esHabil(LocalDate.of(2027, 3, 26))).as("Viernes Santo 2027").isFalse();
        assertThat(CalendarioTarget.esHabil(LocalDate.of(2026, 1, 1))).isFalse();
        assertThat(CalendarioTarget.esHabil(LocalDate.of(2026, 5, 1))).isFalse();
        assertThat(CalendarioTarget.esHabil(LocalDate.of(2026, 12, 25))).isFalse();
        assertThat(CalendarioTarget.esHabil(LocalDate.of(2026, 12, 26))).isFalse();
        assertThat(CalendarioTarget.esHabil(LocalDate.of(2026, 12, 19))).as("sábado").isFalse();
        assertThat(CalendarioTarget.esHabil(LocalDate.of(2026, 4, 2))).as("Jueves Santo sí").isTrue();
        assertThat(CalendarioTarget.esHabil(LocalDate.of(2026, 12, 24))).isTrue();
    }

    @Test
    void sumaDiasHabilesSaltandoFestivos() {
        // Miércoles 23-12-2026 + 2 hábiles: jueves 24 y (25, 26, 27 no) lunes 28.
        assertThat(CalendarioTarget.sumarHabiles(LocalDate.of(2026, 12, 23), 2)).isEqualTo(LocalDate.of(2026, 12, 28));
        assertThat(CalendarioTarget.sumarHabiles(LocalDate.of(2026, 4, 1), 2)).isEqualTo(LocalDate.of(2026, 4, 7));
        assertThat(CalendarioTarget.habilDesde(LocalDate.of(2026, 12, 25))).isEqualTo(LocalDate.of(2026, 12, 28));
        assertThat(CalendarioTarget.habilDesde(LocalDate.of(2026, 12, 22))).isEqualTo(LocalDate.of(2026, 12, 22));
    }
}

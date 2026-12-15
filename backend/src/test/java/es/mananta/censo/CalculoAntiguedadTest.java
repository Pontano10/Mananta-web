package es.mananta.censo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.junit.jupiter.api.Test;

import es.mananta.censo.CalculoAntiguedad.Tramo;
import es.mananta.censo.api.AntiguedadHermano;
import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.MotivoBaja;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.entidad.api.ReglaAntiguedad;

/** Reglas del historial y cálculo de la antigüedad (S16), sin base de datos. */
class CalculoAntiguedadTest {

    private static final LocalDate HOY = LocalDate.of(2026, 12, 15);

    /** Alta en 2000, baja en 2010 (10 años), reingreso en 2020 y sigue. */
    private static final List<Tramo> CON_REINGRESO = List.of(
            new Tramo(LocalDate.of(2020, 1, 1), null, null),
            new Tramo(LocalDate.of(2000, 1, 1), LocalDate.of(2010, 1, 1), MotivoBaja.VOLUNTARIA));

    @Test
    void conPeriodoActualSoloCuentaDesdeElReingreso() {
        var r = CalculoAntiguedad.calcular(CON_REINGRESO, ReglaAntiguedad.PERIODO_ACTUAL);

        assertThat(r.estado()).isEqualTo(EstadoHermano.ACTIVO);
        assertThat(r.ultimaAlta()).isEqualTo(LocalDate.of(2020, 1, 1));
        assertThat(r.ultimaBaja()).isNull();
        assertThat(r.desde()).isEqualTo(LocalDate.of(2020, 1, 1));
        assertThat(CalculoAntiguedad.antiguedad(r.desde(), null, HOY)).isEqualTo(
                new AntiguedadHermano(LocalDate.of(2020, 1, 1), 6, 11));
    }

    @Test
    void conSumaDePeriodosSeSumanLosDiezAniosAnteriores() {
        var r = CalculoAntiguedad.calcular(CON_REINGRESO, ReglaAntiguedad.SUMA_PERIODOS);

        // 2000-01-01 a 2010-01-01 son 3653 días (tres bisiestos: 2000, 2004 y 2008).
        assertThat(r.desde()).isEqualTo(LocalDate.of(2020, 1, 1).minusDays(3653));
        AntiguedadHermano a = CalculoAntiguedad.antiguedad(r.desde(), null, HOY);
        assertThat(a.anios()).isEqualTo(16);
    }

    @Test
    void desdeLaPrimeraAltaNoDescuentaLasBajas() {
        var r = CalculoAntiguedad.calcular(CON_REINGRESO, ReglaAntiguedad.PRIMERA_ALTA);

        assertThat(r.desde()).isEqualTo(LocalDate.of(2000, 1, 1));
        assertThat(CalculoAntiguedad.antiguedad(r.desde(), null, HOY).anios()).isEqualTo(26);
    }

    @Test
    void deBajaLaAntiguedadSeCongelaEnLaFechaDeBaja() {
        List<Tramo> tramos = List.of(new Tramo(LocalDate.of(2001, 3, 1), LocalDate.of(2011, 9, 1), MotivoBaja.IMPAGO));

        var r = CalculoAntiguedad.calcular(tramos, ReglaAntiguedad.PERIODO_ACTUAL);

        assertThat(r.estado()).isEqualTo(EstadoHermano.BAJA);
        assertThat(r.ultimaBaja()).isEqualTo(LocalDate.of(2011, 9, 1));
        assertThat(CalculoAntiguedad.antiguedad(r.desde(), r.ultimaBaja(), HOY))
                .isEqualTo(new AntiguedadHermano(LocalDate.of(2001, 3, 1), 10, 6));
        assertThat(CalculoAntiguedad.antiguedad(r.desde(), r.ultimaBaja(), HOY.plusYears(5)).anios()).isEqualTo(10);
    }

    @Test
    void sumaConDosBajasCuentaSoloElTiempoDeAlta() {
        List<Tramo> tramos = List.of(
                new Tramo(LocalDate.of(2010, 1, 1), LocalDate.of(2012, 1, 1), MotivoBaja.OTRO),
                new Tramo(LocalDate.of(2014, 1, 1), LocalDate.of(2016, 1, 1), MotivoBaja.IMPAGO));

        var r = CalculoAntiguedad.calcular(tramos, ReglaAntiguedad.SUMA_PERIODOS);

        assertThat(r.estado()).isEqualTo(EstadoHermano.BAJA);
        // 730 + 730 días de alta; los dos años de baja (2012-2014) no cuentan.
        assertThat(ChronoUnit.DAYS.between(r.desde(), r.ultimaBaja())).isEqualTo(1460);
    }

    @Test
    void bajaElMismoDiaDelAltaEsValidaYNoSumaNada() {
        List<Tramo> tramos = List.of(
                new Tramo(LocalDate.of(2020, 5, 5), LocalDate.of(2020, 5, 5), MotivoBaja.OTRO),
                new Tramo(LocalDate.of(2021, 1, 1), null, null));

        CalculoAntiguedad.validar(tramos, null, HOY);
        assertThat(CalculoAntiguedad.calcular(tramos, ReglaAntiguedad.SUMA_PERIODOS).desde())
                .isEqualTo(LocalDate.of(2021, 1, 1));
    }

    @Test
    void rechazaSolapesFechasFuturasYAltasAntesDeNacer() {
        assertCampo(List.of(
                new Tramo(LocalDate.of(2000, 1, 1), LocalDate.of(2010, 1, 1), MotivoBaja.OTRO),
                new Tramo(LocalDate.of(2010, 1, 1), null, null)), null, "fechaAlta");
        assertCampo(List.of(new Tramo(HOY.plusDays(1), null, null)), null, "fechaAlta");
        assertCampo(List.of(new Tramo(LocalDate.of(2000, 1, 1), HOY.plusDays(1), MotivoBaja.OTRO)), null, "fechaBaja");
        assertCampo(List.of(new Tramo(LocalDate.of(2000, 1, 1), null, null)), LocalDate.of(2001, 1, 1), "fechaAlta");
        assertCampo(List.of(new Tramo(LocalDate.of(2000, 1, 1), LocalDate.of(1999, 1, 1), MotivoBaja.OTRO)), null,
                "fechaBaja");
    }

    @Test
    void soloElUltimoPeriodoPuedeEstarAbiertoYCadaBajaLlevaMotivo() {
        assertCampo(List.of(
                new Tramo(LocalDate.of(2000, 1, 1), null, null),
                new Tramo(LocalDate.of(2010, 1, 1), null, null)), null, "fechaBaja");
        assertCampo(List.of(new Tramo(LocalDate.of(2000, 1, 1), LocalDate.of(2001, 1, 1), null)), null, "motivoBaja");
        assertCampo(List.of(), null, "periodos");
    }

    @Test
    void trasUnFallecimientoNoHayMasPeriodos() {
        assertCampo(List.of(
                new Tramo(LocalDate.of(2000, 1, 1), LocalDate.of(2005, 1, 1), MotivoBaja.FALLECIMIENTO),
                new Tramo(LocalDate.of(2010, 1, 1), null, null)), null, "motivoBaja");
    }

    private static void assertCampo(List<Tramo> tramos, LocalDate nacimiento, String campo) {
        assertThatThrownBy(() -> CalculoAntiguedad.validar(tramos, nacimiento, HOY))
                .isInstanceOfSatisfying(ExcepcionNegocio.class, e -> assertThat(e.campo()).isEqualTo(campo));
    }
}

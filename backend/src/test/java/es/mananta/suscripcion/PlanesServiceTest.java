package es.mananta.suscripcion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.suscripcion.api.TramoPlan;

/** Validación de los tramos de un plan y elección del tramo según los hermanos activos (S38). */
class PlanesServiceTest {

    private static final List<TramoPlan> TRAMOS = List.of(
            new TramoPlan(50, new BigDecimal("15.00")),
            new TramoPlan(150, new BigDecimal("25.00")),
            new TramoPlan(null, new BigDecimal("40.00")));

    @Test
    void eligeElPrimerTramoQueAlcanzaLosHermanosYElUltimoSinLimite() {
        assertThat(PlanesService.tramoPara(TRAMOS, 0)).isEqualTo(1);
        assertThat(PlanesService.tramoPara(TRAMOS, 1)).isEqualTo(1);
        assertThat(PlanesService.tramoPara(TRAMOS, 50)).isEqualTo(1);
        assertThat(PlanesService.tramoPara(TRAMOS, 51)).isEqualTo(2);
        assertThat(PlanesService.tramoPara(TRAMOS, 150)).isEqualTo(2);
        assertThat(PlanesService.tramoPara(TRAMOS, 151)).isEqualTo(3);
        assertThat(PlanesService.tramoPara(TRAMOS, 1_000_000)).isEqualTo(3);
        assertThat(PlanesService.tramoPara(List.of(new TramoPlan(null, BigDecimal.TEN)), 7)).isEqualTo(1);
    }

    @Test
    void losTramosValidosSeNormalizanADosDecimales() {
        List<TramoPlan> limpios = PlanesService.validarTramos(List.of(
                new TramoPlan(10, new BigDecimal("9.5")), new TramoPlan(null, new BigDecimal("0"))));
        assertThat(limpios).extracting(TramoPlan::importe)
                .containsExactly(new BigDecimal("9.50"), new BigDecimal("0.00"));
        assertThat(PlanesService.describir(limpios)).isEqualTo("≤10: 9.50 · resto: 0.00");
    }

    @Test
    void elUltimoTramoNoTieneLimiteYLosDemasSi() {
        comprobarInvalido(List.of(new TramoPlan(10, BigDecimal.ONE)), "tramos[0].hastaHermanos");
        comprobarInvalido(List.of(new TramoPlan(null, BigDecimal.ONE), new TramoPlan(null, BigDecimal.TEN)),
                "tramos[0].hastaHermanos");
    }

    @Test
    void losLimitesSonEstrictamenteCrecientes() {
        comprobarInvalido(List.of(new TramoPlan(10, BigDecimal.ONE), new TramoPlan(10, BigDecimal.TWO),
                new TramoPlan(null, BigDecimal.TEN)), "tramos[1].hastaHermanos");
        comprobarInvalido(List.of(new TramoPlan(20, BigDecimal.ONE), new TramoPlan(5, BigDecimal.TWO),
                new TramoPlan(null, BigDecimal.TEN)), "tramos[1].hastaHermanos");
        comprobarInvalido(List.of(new TramoPlan(0, BigDecimal.ONE), new TramoPlan(null, BigDecimal.TEN)),
                "tramos[0].hastaHermanos");
    }

    @Test
    void importesNegativosConMasDeDosDecimalesODemasiadoAltosNoValen() {
        comprobarInvalido(List.of(new TramoPlan(null, new BigDecimal("-1"))), "tramos[0].importe");
        comprobarInvalido(List.of(new TramoPlan(null, new BigDecimal("1.005"))), "tramos[0].importe");
        comprobarInvalido(List.of(new TramoPlan(null, new BigDecimal("100000.00"))), "tramos[0].importe");
        comprobarInvalido(List.of(new TramoPlan(null, null)), "tramos[0].importe");
    }

    @Test
    void entreUnoYVeinteTramos() {
        comprobarInvalido(List.of(), "tramos");
        List<TramoPlan> muchos = new ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            muchos.add(new TramoPlan(i * 10, BigDecimal.ONE));
        }
        muchos.add(new TramoPlan(null, BigDecimal.ONE));
        comprobarInvalido(muchos, "tramos");
        muchos.remove(0);
        assertThat(PlanesService.validarTramos(muchos)).hasSize(20);
        comprobarInvalido(Collections.singletonList(null), "tramos[0].importe");
    }

    private static void comprobarInvalido(List<TramoPlan> tramos, String campo) {
        assertThatThrownBy(() -> PlanesService.validarTramos(tramos))
                .isInstanceOfSatisfying(ExcepcionNegocio.class, e -> assertThat(e.campo()).isEqualTo(campo));
    }
}

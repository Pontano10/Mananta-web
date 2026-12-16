package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import es.mananta.entidad.api.InicioEjercicio;
import es.mananta.tesoreria.CalendarioCuotas.Importe;
import es.mananta.tesoreria.CalendarioCuotas.Plazo;
import es.mananta.tesoreria.api.Fraccionamiento;

/** Ejercicios, plazos, reparto de céntimos y prorrateo (S27), sin base de datos. */
class CalendarioCuotasTest {

    private static final InicioEjercicio ENERO = new InicioEjercicio(1, 1);
    private static final InicioEjercicio SEPTIEMBRE = new InicioEjercicio(9, 1);

    private static BigDecimal d(String valor) {
        return new BigDecimal(valor);
    }

    @Test
    void elEjercicioDependeDelInicioConfigurado() {
        assertThat(CalendarioCuotas.ejercicioDe(LocalDate.of(2026, 12, 16), ENERO)).isEqualTo(2026);
        assertThat(CalendarioCuotas.ejercicioDe(LocalDate.of(2026, 8, 31), SEPTIEMBRE)).isEqualTo(2025);
        assertThat(CalendarioCuotas.ejercicioDe(LocalDate.of(2026, 9, 1), SEPTIEMBRE)).isEqualTo(2026);
        assertThat(CalendarioCuotas.etiqueta(2026, ENERO)).isEqualTo("2026");
        assertThat(CalendarioCuotas.etiqueta(2026, SEPTIEMBRE)).isEqualTo("2026/2027");
        assertThat(CalendarioCuotas.fin(2026, SEPTIEMBRE)).isEqualTo(LocalDate.of(2027, 8, 31));
    }

    @Test
    void unInicioEn30DeFebreroSeAjustaAlFinDeMes() {
        assertThat(CalendarioCuotas.inicio(2027, new InicioEjercicio(2, 30))).isEqualTo(LocalDate.of(2027, 2, 28));
    }

    @Test
    void cadaFraccionamientoTieneSusPlazos() {
        assertThat(CalendarioCuotas.plazos(Fraccionamiento.ANUAL, 2026, ENERO)).hasSize(1);
        List<Plazo> trimestres = CalendarioCuotas.plazos(Fraccionamiento.TRIMESTRAL, 2026, SEPTIEMBRE);
        assertThat(trimestres).extracting(Plazo::mesInicio).containsExactly(1, 4, 7, 10);
        assertThat(trimestres.get(1).inicio()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(trimestres.get(1).fin()).isEqualTo(LocalDate.of(2027, 2, 28));
        assertThat(CalendarioCuotas.plazos(Fraccionamiento.SEMESTRAL, 2026, ENERO)).extracting(Plazo::mesInicio)
                .containsExactly(1, 7);
        List<Plazo> meses = CalendarioCuotas.plazos(Fraccionamiento.MENSUAL, 2026, ENERO);
        assertThat(meses).hasSize(12);
        assertThat(meses.getLast().fin()).isEqualTo(LocalDate.of(2026, 12, 31));
    }

    @Test
    void losCentimosSobrantesVanEnElUltimoPlazoYLaSumaCuadra() {
        for (Fraccionamiento f : Fraccionamiento.values()) {
            for (String anual : List.of("100.00", "120.00", "0.01", "9999.99", "33.33", "50.00")) {
                BigDecimal suma = BigDecimal.ZERO;
                for (int n = 1; n <= f.plazos(); n++) {
                    suma = suma.add(CalendarioCuotas.importePlazo(d(anual), f, n));
                }
                assertThat(suma).as(f + " " + anual).isEqualByComparingTo(anual);
            }
        }
        assertThat(CalendarioCuotas.importePlazo(d("100.00"), Fraccionamiento.MENSUAL, 1)).isEqualByComparingTo("8.33");
        assertThat(CalendarioCuotas.importePlazo(d("100.00"), Fraccionamiento.MENSUAL, 12)).isEqualByComparingTo("8.37");
    }

    @Test
    void sinProrrateoElPlazoDelAltaSeCobraEnteroYLosAnterioresNo() {
        List<Plazo> plazos = CalendarioCuotas.plazos(Fraccionamiento.TRIMESTRAL, 2026, ENERO);
        LocalDate alta = LocalDate.of(2026, 5, 20);
        assertThat(CalendarioCuotas.importe(d("120.00"), Fraccionamiento.TRIMESTRAL, plazos.get(0), alta, false)).isNull();
        Importe segundo = CalendarioCuotas.importe(d("120.00"), Fraccionamiento.TRIMESTRAL, plazos.get(1), alta, false);
        assertThat(segundo.importe()).isEqualByComparingTo("30.00");
        assertThat(segundo.prorrateado()).isFalse();
    }

    @Test
    void conProrrateoElPlazoDelAltaSeCobraPorLosMesesQueQuedan() {
        // Cuota anual de 60 €, alta en mayo: paga mayo a diciembre = 8 meses de 12 → 40 €.
        Plazo anual = CalendarioCuotas.plazos(Fraccionamiento.ANUAL, 2026, ENERO).getFirst();
        Importe mayo = CalendarioCuotas.importe(d("60.00"), Fraccionamiento.ANUAL, anual, LocalDate.of(2026, 5, 31), true);
        assertThat(mayo.importe()).isEqualByComparingTo("40.00");
        assertThat(mayo.prorrateado()).isTrue();
        // Alta en enero: el año entero.
        Importe enero = CalendarioCuotas.importe(d("60.00"), Fraccionamiento.ANUAL, anual, LocalDate.of(2026, 1, 15), true);
        assertThat(enero.importe()).isEqualByComparingTo("60.00");
        assertThat(enero.prorrateado()).isFalse();
        // Alta en diciembre: un mes de doce.
        assertThat(CalendarioCuotas.importe(d("60.00"), Fraccionamiento.ANUAL, anual, LocalDate.of(2026, 12, 1), true)
                .importe()).isEqualByComparingTo("5.00");
        // Trimestre: alta en el último mes del trimestre paga 1/3 del plazo.
        Plazo primero = CalendarioCuotas.plazos(Fraccionamiento.TRIMESTRAL, 2026, ENERO).getFirst();
        assertThat(CalendarioCuotas.importe(d("120.00"), Fraccionamiento.TRIMESTRAL, primero,
                LocalDate.of(2026, 3, 10), true).importe()).isEqualByComparingTo("10.00");
    }

    @Test
    void elRedondeoDelProrrateoEsHalfUp() {
        Plazo anual = CalendarioCuotas.plazos(Fraccionamiento.ANUAL, 2026, ENERO).getFirst();
        // 10,00 × 7/12 = 5,8333… → 5,83;  10,01 × 7/12 = 5,8391… → 5,84
        assertThat(CalendarioCuotas.importe(d("10.00"), Fraccionamiento.ANUAL, anual, LocalDate.of(2026, 6, 1), true)
                .importe()).isEqualByComparingTo("5.83");
        assertThat(CalendarioCuotas.importe(d("10.01"), Fraccionamiento.ANUAL, anual, LocalDate.of(2026, 6, 1), true)
                .importe()).isEqualByComparingTo("5.84");
    }

    @Test
    void enMensualElProrrateoNoTieneEfecto() {
        Plazo mayo = CalendarioCuotas.plazos(Fraccionamiento.MENSUAL, 2026, ENERO).get(4);
        Importe importe = CalendarioCuotas.importe(d("120.00"), Fraccionamiento.MENSUAL, mayo, LocalDate.of(2026, 5, 20), true);
        assertThat(importe.importe()).isEqualByComparingTo("10.00");
        assertThat(importe.prorrateado()).isFalse();
    }

    @Test
    void elConceptoNombraElPlazo() {
        List<Plazo> meses = CalendarioCuotas.plazos(Fraccionamiento.MENSUAL, 2026, ENERO);
        assertThat(CalendarioCuotas.concepto(meses.get(2), 2026, ENERO)).isEqualTo("Cuota ordinaria 2026, plazo 3 de 12");
        assertThat(CalendarioCuotas.concepto(CalendarioCuotas.plazos(Fraccionamiento.ANUAL, 2026, SEPTIEMBRE).getFirst(),
                2026, SEPTIEMBRE)).isEqualTo("Cuota ordinaria 2026/2027");
    }

    @Test
    void repartirDaLosCentimosSobrantesAlUltimoPlazoDeCualquierCuota() {
        java.math.BigDecimal total = new java.math.BigDecimal("100.00");
        assertThat(CalendarioCuotas.repartir(total, 3, 1)).isEqualByComparingTo("33.33");
        assertThat(CalendarioCuotas.repartir(total, 3, 3)).isEqualByComparingTo("33.34");
        assertThat(CalendarioCuotas.repartir(total, 1, 1)).isEqualByComparingTo("100.00");
        java.math.BigDecimal suma = java.math.BigDecimal.ZERO;
        for (int n = 1; n <= 12; n++) {
            suma = suma.add(CalendarioCuotas.repartir(new java.math.BigDecimal("0.07"), 12, n));
        }
        assertThat(suma).isEqualByComparingTo("0.07");
    }
}

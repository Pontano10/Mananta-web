package es.mananta.donativos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import es.mananta.donativos.api.NaturalezaDonante;

/** Diseño de registro del modelo 182 y reglas de porcentaje y recurrencia (S42). */
class FicheroModelo182Test {

    private static final FicheroModelo182.Declarante ORDINARIA = new FicheroModelo182.Declarante(2025, "R1400001J",
            "Cofradía de Nuestro Padre Jesús", "957000000", "Pérez Ruiz Ana", "1822025000001", false, null);

    /** Campo de un registro por posiciones de la AEAT (empiezan en 1, ambas incluidas). */
    private static String campo(String registro, int desde, int hasta) {
        return registro.substring(desde - 1, hasta);
    }

    @Test
    void registroDelDeclarante() {
        String r = FicheroModelo182.tipo1(ORDINARIA, 3, new BigDecimal("1234.56"));
        assertThat(r).hasSize(250);
        assertThat(campo(r, 1, 1)).isEqualTo("1");
        assertThat(campo(r, 2, 4)).isEqualTo("182");
        assertThat(campo(r, 5, 8)).isEqualTo("2025");
        assertThat(campo(r, 9, 17)).isEqualTo("R1400001J");
        assertThat(campo(r, 18, 57)).isEqualTo("%-40s".formatted("COFRADIA DE NUESTRO PADRE JESUS"));
        assertThat(campo(r, 58, 58)).isEqualTo("T");
        assertThat(campo(r, 59, 67)).isEqualTo("957000000");
        assertThat(campo(r, 68, 107)).isEqualTo("%-40s".formatted("PEREZ RUIZ ANA"));
        assertThat(campo(r, 108, 120)).isEqualTo("1822025000001");
        assertThat(campo(r, 121, 122)).isEqualTo("  ");
        assertThat(campo(r, 123, 135)).isEqualTo("0000000000000");
        assertThat(campo(r, 136, 144)).isEqualTo("000000003");
        assertThat(campo(r, 145, 159)).isEqualTo("000000000123456");
        assertThat(campo(r, 160, 160)).isEqualTo("1");
        assertThat(campo(r, 161, 250)).isBlank();
    }

    @Test
    void declaracionSustitutiva() {
        FicheroModelo182.Declarante d = new FicheroModelo182.Declarante(2025, "R1400001J", "Cofradía", "957000000",
                "Ana", "1822025000002", true, "1822025000001");
        String r = FicheroModelo182.tipo1(d, 1, BigDecimal.TEN);
        assertThat(campo(r, 121, 122)).isEqualTo(" S");
        assertThat(campo(r, 123, 135)).isEqualTo("1822025000001");
    }

    @Test
    void registroDeUnDonantePersonaFisica() {
        FicheroModelo182.Declarado x = new FicheroModelo182.Declarado("12345678Z", "Pérez Núñez María José", "14",
                new BigDecimal("45"), new BigDecimal("300.50"), false, NaturalezaDonante.FISICA, true);
        String r = FicheroModelo182.tipo2(ORDINARIA, x);
        assertThat(r).hasSize(250);
        assertThat(campo(r, 1, 1)).isEqualTo("2");
        assertThat(campo(r, 2, 4)).isEqualTo("182");
        assertThat(campo(r, 5, 8)).isEqualTo("2025");
        assertThat(campo(r, 9, 17)).isEqualTo("R1400001J");
        assertThat(campo(r, 18, 26)).isEqualTo("12345678Z");
        assertThat(campo(r, 27, 35)).isBlank();
        assertThat(campo(r, 36, 75)).isEqualTo("%-40s".formatted("PEREZ NUÑEZ MARIA JOSE"));
        assertThat(campo(r, 76, 77)).isEqualTo("14");
        assertThat(campo(r, 78, 78)).isEqualTo("A");
        assertThat(campo(r, 79, 83)).isEqualTo("04500");
        assertThat(campo(r, 84, 96)).isEqualTo("0000000030050");
        assertThat(campo(r, 97, 97)).isEqualTo(" ");
        assertThat(campo(r, 98, 104)).isEqualTo("0000000");
        assertThat(campo(r, 105, 105)).isEqualTo("F");
        assertThat(campo(r, 106, 106)).isEqualTo(" ");
        assertThat(campo(r, 107, 110)).isEqualTo("0000");
        assertThat(campo(r, 111, 131)).isBlank();
        assertThat(campo(r, 132, 132)).isEqualTo("1");
        assertThat(campo(r, 133, 250)).isBlank();
    }

    @Test
    void registroDeUnDonativoEnEspecieDePersonaJuridica() {
        FicheroModelo182.Declarado x = new FicheroModelo182.Declarado("A58000001", "Flores del Genil, S.L.", "41",
                new BigDecimal("40"), new BigDecimal("1000"), true, NaturalezaDonante.JURIDICA, false);
        String r = FicheroModelo182.tipo2(ORDINARIA, x);
        assertThat(campo(r, 18, 26)).isEqualTo("A58000001");
        assertThat(campo(r, 36, 75).strip()).isEqualTo("FLORES DEL GENIL S L");
        assertThat(campo(r, 79, 83)).isEqualTo("04000");
        assertThat(campo(r, 84, 96)).isEqualTo("0000000100000");
        assertThat(campo(r, 97, 97)).isEqualTo("X");
        assertThat(campo(r, 105, 105)).isEqualTo("J");
        assertThat(campo(r, 132, 132)).isEqualTo("2");
    }

    @Test
    void ficheroIso88591ConCrLfYTotal() {
        List<FicheroModelo182.Declarado> lista = List.of(
                new FicheroModelo182.Declarado("12345678Z", "Peña Ibáñez Begoña", "14", new BigDecimal("80"),
                        new BigDecimal("50"), false, NaturalezaDonante.FISICA, false),
                new FicheroModelo182.Declarado("12345678Z", "Peña Ibáñez Begoña", "14", new BigDecimal("80"),
                        new BigDecimal("25.25"), true, NaturalezaDonante.FISICA, false));
        byte[] bytes = FicheroModelo182.generar(ORDINARIA, lista);
        assertThat(bytes).hasSize(3 * 252);
        String texto = new String(bytes, StandardCharsets.ISO_8859_1);
        String[] lineas = texto.split("\r\n", -1);
        assertThat(lineas).hasSize(4);
        assertThat(lineas[3]).isEmpty();
        assertThat(campo(lineas[0], 136, 144)).isEqualTo("000000002");
        assertThat(campo(lineas[0], 145, 159)).isEqualTo("000000000007525");
        // La Ñ se conserva y ocupa un byte en ISO-8859-1.
        assertThat(campo(lineas[1], 36, 75).strip()).isEqualTo("PEÑA IBAÑEZ BEGOÑA");
        assertThat(bytes[252 + 35]).isEqualTo((byte) 'P');
        assertThat(bytes[252 + 37]).isEqualTo((byte) 0xD1);
    }

    @Test
    void limpiezaDeTextos() {
        assertThat(FicheroModelo182.limpiar("  Asociación  «Cultural» d'Arte & Ç-ü ")).isEqualTo("ASOCIACION CULTURAL D ARTE Ç U");
        assertThat(FicheroModelo182.alfa("Ñ", 3)).isEqualTo("Ñ  ");
        assertThat(FicheroModelo182.alfa("A".repeat(39) + " BCD", 40)).isEqualTo("A".repeat(39) + " ");
        assertThat(FicheroModelo182.alfa(null, 2)).isEqualTo("  ");
        assertThat(FicheroModelo182.nif("x1234567l")).isEqualTo("X1234567L");
        assertThat(FicheroModelo182.nif("1234567L")).isEqualTo("01234567L");
        assertThatThrownBy(() -> FicheroModelo182.num(1000, 3)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FicheroModelo182.num(-1, 3)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void porcentajes() {
        BigDecimal p250 = new BigDecimal("250.00");
        assertThat(FicheroModelo182.porcentaje(NaturalezaDonante.FISICA, p250, true)).isEqualByComparingTo("80");
        assertThat(FicheroModelo182.porcentaje(NaturalezaDonante.FISICA, new BigDecimal("250.01"), false))
                .isEqualByComparingTo("40");
        assertThat(FicheroModelo182.porcentaje(NaturalezaDonante.FISICA, new BigDecimal("250.01"), true))
                .isEqualByComparingTo("45");
        assertThat(FicheroModelo182.porcentaje(NaturalezaDonante.JURIDICA, BigDecimal.TEN, false)).isEqualByComparingTo("40");
        assertThat(FicheroModelo182.porcentaje(NaturalezaDonante.JURIDICA, BigDecimal.TEN, true)).isEqualByComparingTo("50");
    }

    @Test
    void recurrencia() {
        BigDecimal cien = new BigDecimal("100");
        BigDecimal cincuenta = new BigDecimal("50");
        assertThat(FicheroModelo182.recurrente(cien, cien, cien)).isTrue();
        assertThat(FicheroModelo182.recurrente(cien, cien, cincuenta)).isTrue();
        // Sin donativo hace dos años, o con el del año anterior menor, o reduciendo este año: no.
        assertThat(FicheroModelo182.recurrente(cien, cien, BigDecimal.ZERO)).isFalse();
        assertThat(FicheroModelo182.recurrente(cien, cincuenta, cien)).isFalse();
        assertThat(FicheroModelo182.recurrente(cincuenta, cien, cien)).isFalse();
    }

    @Test
    void provinciasYJustificante() {
        assertThat(Modelo182Service.provinciaValida("14")).isTrue();
        assertThat(Modelo182Service.provinciaValida("52")).isTrue();
        assertThat(Modelo182Service.provinciaValida("00")).isFalse();
        assertThat(Modelo182Service.provinciaValida("53")).isFalse();
        assertThat(Modelo182Service.justificantePropuesto(2025, 0)).isEqualTo("1822025000001").hasSize(13);
        assertThat(Modelo182Service.justificantePropuesto(2025, 11)).isEqualTo("1822025000012");
    }
}

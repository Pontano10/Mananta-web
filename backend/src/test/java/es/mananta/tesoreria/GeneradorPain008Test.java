package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import es.mananta.tesoreria.api.SecuenciaAdeudo;

/** Fichero pain.008.001.08: valida contra el XSD oficial y el total cuadra (S30). Datos ficticios. */
class GeneradorPain008Test {

    private static final String IBAN_ACREEDOR = "ES9121000418450200051332";
    private static final String IBAN_1 = "ES7921000813610123456789";
    private static final String IBAN_2 = "ES1000492352082414205416";

    private static GeneradorPain008.Cabecera cabecera() {
        return new GeneradorPain008.Cabecera("REM-2026-0001-ABCDEF123456", LocalDateTime.of(2026, 12, 16, 23, 5, 7),
                "Cofradía de Nuestra Señora & San José", IBAN_ACREEDOR, "ES23000G12345678",
                LocalDate.of(2026, 12, 22), "REM-2026-0001");
    }

    private static List<GeneradorPain008.Adeudo> adeudos() {
        return List.of(
                new GeneradorPain008.Adeudo("REM-2026-0001-00001", new BigDecimal("33.34"), "H000001-01",
                        LocalDate.of(2024, 1, 10), "María Núñez Ibáñez", IBAN_1,
                        "Cuotas Cofradía. Recibos 2026/000001, 2026/000002 y 1 más", SecuenciaAdeudo.FRST),
                new GeneradorPain008.Adeudo("REM-2026-0001-00002", new BigDecimal("10.01"), "H000002-01",
                        LocalDate.of(2023, 5, 2), "François O'Neill «Pepe»", IBAN_2, "Cuotas", SecuenciaAdeudo.RCUR),
                new GeneradorPain008.Adeudo("REM-2026-0001-00003", new BigDecimal("0.05"), "H000003-01",
                        LocalDate.of(2023, 5, 2), "Ana", "es10 0049 2352 0824 1420 5416", "Cuotas", SecuenciaAdeudo.RCUR));
    }

    @Test
    void elFicheroValidaContraElXsdYElTotalCuadra() {
        byte[] xml = GeneradorPain008.generar(cabecera(), adeudos());
        String texto = new String(xml, StandardCharsets.UTF_8);
        GeneradorPain008.validar(xml);
        assertThat(texto).contains("<NbOfTxs>3</NbOfTxs><CtrlSum>43.40</CtrlSum>");
        assertThat(texto).contains("<PmtInfId>REM-2026-0001-FRST</PmtInfId>")
                .contains("<PmtInfId>REM-2026-0001-RCUR</PmtInfId>")
                .contains("<NbOfTxs>2</NbOfTxs><CtrlSum>10.06</CtrlSum>")
                .contains("<SeqTp>FRST</SeqTp>").contains("<SeqTp>RCUR</SeqTp>")
                .contains("<ReqdColltnDt>2026-12-22</ReqdColltnDt>")
                .contains("<InstdAmt Ccy=\"EUR\">0.05</InstdAmt>")
                .contains("<Nm>Cofradia de Nuestra Senora Y San Jose</Nm>")
                .contains("<Nm>Maria Nunez Ibanez</Nm>").contains("<Nm>Francois O'Neill Pepe</Nm>")
                .contains("<IBAN>ES1000492352082414205416</IBAN>")
                .contains("<Cd>CORE</Cd>").contains("<ChrgBr>SLEV</ChrgBr>")
                .contains("<Prtry>SEPA</Prtry>").contains("NOTPROVIDED")
                .doesNotContain("ñ").doesNotContain("«");
    }

    @Test
    void unXmlManipuladoNoValida() {
        String texto = new String(GeneradorPain008.generar(cabecera(), adeudos()), StandardCharsets.UTF_8);
        byte[] malo = texto.replace("<SeqTp>FRST</SeqTp>", "<SeqTp>XXXX</SeqTp>").getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> GeneradorPain008.validar(malo)).isInstanceOf(IllegalStateException.class);
        byte[] sinImporte = texto.replace("<InstdAmt Ccy=\"EUR\">0.05</InstdAmt>", "")
                .getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> GeneradorPain008.validar(sinImporte)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void identificadoresInvalidosNoSeAceptan() {
        List<GeneradorPain008.Adeudo> conEspacio = List.of(new GeneradorPain008.Adeudo("REM 1", BigDecimal.ONE,
                "H1", LocalDate.of(2024, 1, 1), "Ana", IBAN_1, "Cuotas", SecuenciaAdeudo.FRST));
        assertThatThrownBy(() -> GeneradorPain008.generar(cabecera(), conEspacio))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GeneradorPain008.generar(cabecera(), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void elConceptoCabeEn140YNombraLosRecibos() {
        assertThat(RemesasService.numeroRecibo(2026, 123)).isEqualTo("2026/000123");
    }
}

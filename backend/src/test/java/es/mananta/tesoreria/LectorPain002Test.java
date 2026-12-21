package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import es.mananta.comun.sepa.MotivosDevolucion;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.tesoreria.Pain002.Tx;

/** Lector del informe pain.002 del banco (S31). Datos ficticios. */
class LectorPain002Test {

    @Test
    void leeLasDosVersionesYSoloCuentaLosRechazos() {
        for (String version : new String[] { Pain002.V03, Pain002.V10 }) {
            LectorPain002.Informe i = LectorPain002.leer(Pain002.fichero(version, "REM-2026-0001-ABC", "PART",
                    new Tx("REM-2026-0001-00001", "RJCT", "AM04", "30.00"),
                    new Tx("REM-2026-0001-00002", "ACCP", null, "10.00"),
                    new Tx("REM-2026-0001-00003", null, "MD06", null),
                    new Tx("REM-2026-0001-00004", "RJCT", null, "5.5")));
            assertThat(i.formato()).isEqualTo(version);
            assertThat(i.msgIdOriginal()).isEqualTo("REM-2026-0001-ABC");
            assertThat(i.fecha()).isEqualTo(LocalDate.of(2026, 1, 20));
            assertThat(i.grupoRechazado()).isFalse();
            assertThat(i.otras()).isEqualTo(1);
            assertThat(i.rechazadas()).extracting(LectorPain002.Transaccion::endToEndId)
                    .containsExactly("REM-2026-0001-00001", "REM-2026-0001-00003", "REM-2026-0001-00004");
            assertThat(i.rechazadas()).extracting(LectorPain002.Transaccion::motivo)
                    .containsExactly("AM04", "MD06", "MS03");
            assertThat(i.rechazadas().get(0).importe()).isEqualByComparingTo("30.00");
            assertThat(i.rechazadas().get(1).importe()).isNull();
            assertThat(i.rechazadas().get(2).importe()).isEqualTo(new BigDecimal("5.50"));
        }
    }

    @Test
    void unRechazoDeLaRemesaEnteraSeDistingue() {
        LectorPain002.Informe i = LectorPain002.leer(Pain002.fichero(Pain002.V03, "REM-2026-0002-X", "RJCT"));
        assertThat(i.grupoRechazado()).isTrue();
        assertThat(i.motivoGrupo()).isEqualTo("FF01");
        assertThat(i.rechazadas()).isEmpty();
    }

    @Test
    void rechazaOtrosMensajesXmlRotoYEntidadesExternas() {
        assertThat(codigo(() -> LectorPain002.leer("""
                <?xml version="1.0"?><Document xmlns="urn:iso:std:iso:20022:tech:xsd:pain.008.001.08"/>"""
                .getBytes(StandardCharsets.UTF_8)))).isEqualTo(CodigoError.FORMATO_NO_ADMITIDO);
        assertThat(codigo(() -> LectorPain002.leer("""
                <?xml version="1.0"?><Document xmlns="urn:iso:std:iso:20022:tech:xsd:camt.054.001.08"/>"""
                .getBytes(StandardCharsets.UTF_8)))).isEqualTo(CodigoError.FORMATO_NO_ADMITIDO);
        assertThat(codigo(() -> LectorPain002.leer("no es xml".getBytes(StandardCharsets.UTF_8))))
                .isEqualTo(CodigoError.FICHERO_NO_VALIDO);
        assertThat(codigo(() -> LectorPain002.leer(new byte[0]))).isEqualTo(CodigoError.FICHERO_NO_VALIDO);
        // XXE y «billion laughs»: cualquier DTD se rechaza antes de expandir nada.
        String xxe = """
                <?xml version="1.0"?>
                <!DOCTYPE Document [<!ENTITY x SYSTEM "file:///etc/passwd">]>
                <Document xmlns="urn:iso:std:iso:20022:tech:xsd:pain.002.001.03"><CstmrPmtStsRpt>
                <OrgnlGrpInfAndSts><OrgnlMsgId>&x;</OrgnlMsgId></OrgnlGrpInfAndSts></CstmrPmtStsRpt></Document>""";
        assertThat(codigo(() -> LectorPain002.leer(xxe.getBytes(StandardCharsets.UTF_8))))
                .isEqualTo(CodigoError.FICHERO_NO_VALIDO);
        String risas = """
                <?xml version="1.0"?>
                <!DOCTYPE l [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;">]>
                <Document xmlns="urn:iso:std:iso:20022:tech:xsd:pain.002.001.03">&b;</Document>""";
        assertThat(codigo(() -> LectorPain002.leer(risas.getBytes(StandardCharsets.UTF_8))))
                .isEqualTo(CodigoError.FICHERO_NO_VALIDO);
        // Un pain.002 sin la parte del grupo original no es un informe completo.
        assertThat(codigo(() -> LectorPain002.leer("""
                <Document xmlns="urn:iso:std:iso:20022:tech:xsd:pain.002.001.10"><CstmrPmtStsRpt/></Document>"""
                .getBytes(StandardCharsets.UTF_8)))).isEqualTo(CodigoError.FICHERO_NO_VALIDO);
    }

    @Test
    void importeIlegibleYDemasiadasOperaciones() {
        assertThat(codigo(() -> LectorPain002.leer(Pain002.fichero(Pain002.V03, "M", null,
                new Tx("E1", "RJCT", "AM04", "treinta"))))).isEqualTo(CodigoError.FICHERO_NO_VALIDO);
        Tx[] muchas = new Tx[LectorPain002.MAX_TRANSACCIONES + 1];
        for (int i = 0; i < muchas.length; i++) {
            muchas[i] = new Tx("E" + i, "ACCP", null, null);
        }
        assertThat(codigo(() -> LectorPain002.leer(Pain002.fichero(Pain002.V03, "M", null, muchas))))
                .isEqualTo(CodigoError.DEMASIADAS_FILAS);
    }

    @Test
    void unImporteConExponenteSeRechazaSinCalcularlo() {
        // Regresión (estabilización E6): «1E+600000000» costaba minutos de CPU y cientos de MB antes de fallar.
        for (String importe : new String[] { "1E+600000000", "1E-600000000", "1e3", "-5.00", "12.345", "12345678901" }) {
            long inicio = System.nanoTime();
            assertThat(codigo(() -> LectorPain002.leer(Pain002.fichero(Pain002.V03, "M", null,
                    new Tx("E1", "RJCT", "AM04", importe))))).as(importe).isEqualTo(CodigoError.FICHERO_NO_VALIDO);
            assertThat(System.nanoTime() - inicio).as(importe).isLessThan(2_000_000_000L);
        }
    }

    @Test
    void laFechaDelInformeEsElDiaEnMadrid() {
        assertThat(LectorPain002.fecha("2026-03-14T23:30:00Z")).isEqualTo(LocalDate.of(2026, 3, 15));
        assertThat(LectorPain002.fecha("2026-07-14T22:30:00+00:00")).isEqualTo(LocalDate.of(2026, 7, 15));
        assertThat(LectorPain002.fecha("2026-03-14T23:30:00")).isEqualTo(LocalDate.of(2026, 3, 14));
        assertThat(LectorPain002.fecha("2026-03-14")).isEqualTo(LocalDate.of(2026, 3, 14));
        assertThat(LectorPain002.fecha("ayer")).isNull();
    }

    @Test
    void elMotivoDelBloqueSoloSeHeredaSiElBloqueSeRechazo() {
        String plantilla = """
                <Document xmlns="urn:iso:std:iso:20022:tech:xsd:pain.002.001.03"><CstmrPmtStsRpt>
                  <GrpHdr><MsgId>B</MsgId><CreDtTm>2026-01-20T09:15:00</CreDtTm></GrpHdr>
                  <OrgnlGrpInfAndSts><OrgnlMsgId>M</OrgnlMsgId><GrpSts>PART</GrpSts></OrgnlGrpInfAndSts>
                  <OrgnlPmtInfAndSts><OrgnlPmtInfId>B1</OrgnlPmtInfId><PmtInfSts>%s</PmtInfSts>
                    <StsRsnInf><Rsn><Cd>AM04</Cd></Rsn></StsRsnInf>
                    <TxInfAndSts><OrgnlEndToEndId>E1</OrgnlEndToEndId></TxInfAndSts>
                  </OrgnlPmtInfAndSts></CstmrPmtStsRpt></Document>""";
        LectorPain002.Informe parcial = LectorPain002.leer(plantilla.formatted("PART").getBytes(StandardCharsets.UTF_8));
        assertThat(parcial.rechazadas()).isEmpty();
        assertThat(parcial.otras()).isEqualTo(1);
        LectorPain002.Informe rechazado = LectorPain002.leer(plantilla.formatted("RJCT").getBytes(StandardCharsets.UTF_8));
        assertThat(rechazado.rechazadas()).extracting(LectorPain002.Transaccion::motivo).containsExactly("AM04");
    }

    @Test
    void motivos() {
        assertThat(MotivosDevolucion.conocido("AM04")).isTrue();
        assertThat(MotivosDevolucion.conocido("ZZ99")).isFalse();
        assertThat(MotivosDevolucion.cuentaOMandatoInvalido("AC04")).isTrue();
        assertThat(MotivosDevolucion.cuentaOMandatoInvalido("MD07")).isTrue();
        assertThat(MotivosDevolucion.cuentaOMandatoInvalido("AM04")).isFalse();
        assertThat(MotivosDevolucion.CONOCIDOS).contains(MotivosDevolucion.POR_DEFECTO, LectorPain002.MOTIVO_SIN_ESPECIFICAR);
    }

    private static CodigoError codigo(Runnable r) {
        try {
            r.run();
        } catch (ExcepcionNegocio e) {
            return e.codigo();
        }
        assertThatThrownBy(() -> { }).as("Se esperaba un error").isNotNull();
        return null;
    }
}

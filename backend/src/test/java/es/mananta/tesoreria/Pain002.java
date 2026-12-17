package es.mananta.tesoreria;

import java.nio.charset.StandardCharsets;

/** Ficheros pain.002 de ejemplo para las pruebas (datos ficticios), con la forma que entregan los bancos. */
final class Pain002 {

    static final String V03 = "pain.002.001.03";
    static final String V10 = "pain.002.001.10";

    private Pain002() {
    }

    /** Una operación del informe: {@code estado} puede ser {@code null} (solo motivo) e {@code importe} también. */
    record Tx(String endToEndId, String estado, String motivo, String importe) {
    }

    static byte[] fichero(String version, String msgIdOriginal, String estadoGrupo, Tx... txs) {
        StringBuilder x = new StringBuilder("""
                <?xml version="1.0" encoding="UTF-8"?>
                <Document xmlns="urn:iso:std:iso:20022:tech:xsd:%s">
                  <CstmrPmtStsRpt>
                    <GrpHdr><MsgId>DEV-BANCO-0001</MsgId><CreDtTm>2026-01-20T09:15:00</CreDtTm>
                      <InitgPty><Nm>BANCO DE PRUEBA</Nm></InitgPty></GrpHdr>
                    <OrgnlGrpInfAndSts><OrgnlMsgId>%s</OrgnlMsgId><OrgnlMsgNmId>pain.008.001.08</OrgnlMsgNmId>
                """.formatted(version, msgIdOriginal));
        if (estadoGrupo != null) {
            x.append("<GrpSts>").append(estadoGrupo).append("</GrpSts>");
            if ("RJCT".equals(estadoGrupo) && txs.length == 0) {
                x.append("<StsRsnInf><Rsn><Cd>FF01</Cd></Rsn></StsRsnInf>");
            }
        }
        x.append("</OrgnlGrpInfAndSts>");
        if (txs.length > 0) {
            x.append("<OrgnlPmtInfAndSts><OrgnlPmtInfId>BLOQUE-RCUR</OrgnlPmtInfId>");
            for (Tx t : txs) {
                x.append("<TxInfAndSts><StsId>").append(t.endToEndId()).append("-D</StsId>");
                x.append("<OrgnlEndToEndId>").append(t.endToEndId()).append("</OrgnlEndToEndId>");
                if (t.estado() != null) {
                    x.append("<TxSts>").append(t.estado()).append("</TxSts>");
                }
                if (t.motivo() != null) {
                    x.append("<StsRsnInf><Orgtr><Nm>BANCO</Nm></Orgtr><Rsn><Cd>").append(t.motivo())
                            .append("</Cd></Rsn></StsRsnInf>");
                }
                if (t.importe() != null) {
                    x.append("<OrgnlTxRef><Amt><InstdAmt Ccy=\"EUR\">").append(t.importe())
                            .append("</InstdAmt></Amt><ReqdColltnDt>2026-01-15</ReqdColltnDt>")
                            .append("<DbtrAcct><Id><IBAN>ES7921000813610123456789</IBAN></Id></DbtrAcct></OrgnlTxRef>");
                }
                x.append("</TxInfAndSts>");
            }
            x.append("</OrgnlPmtInfAndSts>");
        }
        x.append("</CstmrPmtStsRpt></Document>");
        return x.toString().getBytes(StandardCharsets.UTF_8);
    }
}

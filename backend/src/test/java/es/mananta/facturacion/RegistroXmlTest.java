package es.mananta.facturacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import es.mananta.facturacion.RegistroXml.Alta;
import es.mananta.facturacion.RegistroXml.Anterior;
import es.mananta.facturacion.RegistroXml.Anulacion;
import es.mananta.facturacion.RegistroXml.IdFactura;
import es.mananta.facturacion.RegistroXml.Registro;
import es.mananta.facturacion.RegistroXml.Sistema;
import es.mananta.facturacion.api.FacturaDetalle.Linea;
import es.mananta.facturacion.api.TipoFactura;
import es.mananta.facturacion.api.TratamientoIva;

/** Huella con los ejemplos oficiales de la AEAT y mensajes contra sus esquemas (S43). */
class RegistroXmlTest {

    private static final Instant MOMENTO = Instant.parse("2026-07-01T10:00:00Z");
    private static final Sistema SISTEMA = new Sistema("Productor SL", "B12345674", "MW", "1.0", "instalacion-1");
    private static final IdFactura ID = new IdFactura("G14000002", "F-2026-0002", LocalDate.of(2026, 7, 1));
    private static final Anterior ANTERIOR =
            new Anterior(new IdFactura("G14000002", "F-2026-0001", LocalDate.of(2026, 6, 30)), "A".repeat(64));

    @Test
    void huellasDeLosEjemplosOficiales() {
        String primera = HuellaRegistro.alta("89890001K", "12345678/G33", "01-01-2024", "F1", "12.35", "123.45", null,
                "2024-01-01T19:20:30+01:00");
        assertThat(primera).isEqualTo("3C464DAF61ACB827C65FDA19F352A4E3BDC2C640E9E9FC4CC058073F38F12F60");
        String segunda = HuellaRegistro.alta("89890001K", "12345679/G34", "01-01-2024", "F1", "12.35", "123.45", primera,
                "2024-01-01T19:20:35+01:00");
        assertThat(segunda).isEqualTo("F7B94CFD8924EDFF273501B01EE5153E4CE8F259766F88CF6ACB8935802A2B97");
        assertThat(HuellaRegistro.anulacion("89890001K", "12345679/G34", "01-01-2024", segunda,
                "2024-01-01T19:20:40+01:00"))
                .isEqualTo("177547C0D57AC74748561D054A9CEC14B4C4EA23D1BEFD6F2E69E3A388F90C68");
    }

    @Test
    void todosLosRegistrosCumplenLosEsquemasDeLaAeat() throws Exception {
        List<String> registros = new ArrayList<>();
        registros.add(alta(TipoFactura.F1, false, null, null).xml());
        registros.add(alta(TipoFactura.F1, true, "X", ANTERIOR).xml());
        registros.add(alta(TipoFactura.F1, true, "S", ANTERIOR).xml());
        for (TipoFactura tipo : TipoFactura.values()) {
            registros.add(alta(tipo, false, null, ANTERIOR).xml());
        }
        for (boolean si : List.of(true, false)) {
            registros.add(RegistroXml.anulacion(new Anulacion(ID, si, !si), ANTERIOR, SISTEMA, MOMENTO).xml());
        }
        EsquemasAeat.validar(RegistroXml.envio("G14000002", "Corporación «Prueba» & Cía", true, registros));
        EsquemasAeat.validar(RegistroXml.envio("G14000002", "Corporación", false, registros.subList(0, 1)));
    }

    @Test
    void laHuellaDelXmlSaleDeSusPropiosTextos() {
        Registro r = alta(TipoFactura.F1, false, null, ANTERIOR);
        assertThat(r.xml()).contains("<sf:FechaHoraHusoGenRegistro>2026-07-01T12:00:00+02:00<",
                "<sf:CuotaTotal>21.00<", "<sf:ImporteTotal>171.00<", "<sf:OperacionExenta>E1<", "<sf:Huella>" + r.huella());
        assertThat(r.huella()).isEqualTo(HuellaRegistro.alta("G14000002", "F-2026-0002", "01-07-2026", "F1", "21.00",
                "171.00", "A".repeat(64), "2026-07-01T12:00:00+02:00"));
    }

    @Test
    void unTextoConCaracteresRarosSigueSiendoUnXmlValido() {
        String raro = "Cena <de> hermandad & \"música\" \u0000\u0007 😀 \uD83D fin";
        Alta a = new Alta(ID, "Entidad", false, null, TipoFactura.F1, null, null, raro.repeat(30), raro, "12345678Z",
                calculo().desglose(), calculo().cuota(), calculo().total());
        String xml = RegistroXml.alta(a, null, SISTEMA, MOMENTO).xml();
        assertThatCode(() -> EsquemasAeat.validar(RegistroXml.envio("G14000002", "Entidad", false, List.of(xml))))
                .doesNotThrowAnyException();
    }

    @Test
    void elIvaSeCalculaSobreLaSumaDeCadaTipo() {
        // Línea a línea serían 0,02 + 0,02 + 0,02; sobre la suma (0,24) es 0,05.
        CalculoFactura c = CalculoFactura.de(List.of(linea("0.08", TratamientoIva.IVA_21),
                linea("0.08", TratamientoIva.IVA_21), linea("0.08", TratamientoIva.IVA_21)));
        assertThat(c.cuota()).isEqualByComparingTo("0.05");
        assertThat(CalculoFactura.de(List.of(linea("-10.05", TratamientoIva.IVA_10))).cuota())
                .isEqualByComparingTo("-1.01");
    }

    private static Registro alta(TipoFactura tipo, boolean subsanacion, String rechazo, Anterior anterior) {
        return RegistroXml.alta(new Alta(ID, "Corporación de prueba", subsanacion, rechazo, tipo,
                tipo.rectificativa() ? ANTERIOR.factura() : null, LocalDate.of(2026, 6, 15), "Alquiler de la sede",
                tipo.simplificada() ? null : "Ana Pérez", tipo.simplificada() ? null : "12345678Z",
                calculo().desglose(), calculo().cuota(), calculo().total()), anterior, SISTEMA, MOMENTO);
    }

    private static CalculoFactura calculo() {
        return CalculoFactura.de(List.of(linea("100", TratamientoIva.IVA_21), linea("50", TratamientoIva.EXENTA_ART_20)));
    }

    private static Linea linea(String base, TratamientoIva t) {
        return new Linea("Concepto", new BigDecimal(base), t);
    }
}

package es.mananta.facturacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import es.mananta.AeatSimulada;
import es.mananta.facturacion.PropiedadesFacturacion.Entorno;
import es.mananta.facturacion.PropiedadesFacturacion.Productor;

/** Encender la facturación exige todos los datos; apagada no exige nada (S43). */
class PropiedadesFacturacionTest {

    private static final Productor PRODUCTOR =
            new Productor("Productor SL", "B12345674", "Calle Prueba 1", LocalDate.of(2026, 1, 1), "Puente Genil");

    @Test
    void apagadaNoExigeNada() {
        assertThatCode(() -> new PropiedadesFacturacion(false, null, null, false, null, null, null, null, null))
                .doesNotThrowAnyException();
    }

    @Test
    void encendidaSinDatosDiceCualesFaltan() {
        assertThatThrownBy(() -> new PropiedadesFacturacion(true, null, "", false, "", "", null, "", ""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContainingAll("CERTIFICADO", "ID_SISTEMA", "VERSION", "PRODUCTOR_NOMBRE", "PRODUCTOR_NIF",
                        "DECLARACION_FECHA", "DECLARACION_LUGAR");
    }

    @Test
    void enProduccionNoSePuedeDesviarElEnvio() {
        assertThatThrownBy(() -> propiedades(Entorno.PRODUCCION, "http://localhost/otra", false))
                .hasMessageContaining("URL_ENVIO");
        assertThat(propiedades(Entorno.PRODUCCION, null, false).direccionEnvio()).hasToString(
                "https://www1.agenciatributaria.gob.es/wlpl/TIKE-CONT/ws/SistemaFacturacion/VerifactuSOAP");
        assertThat(propiedades(Entorno.PRUEBAS, "", true).direccionEnvio())
                .hasToString("https://prewww10.aeat.es/wlpl/TIKE-CONT/ws/SistemaFacturacion/VerifactuSOAP");
    }

    @Test
    void laClaveNoSaleAlEscribirLasPropiedades() {
        assertThat(propiedades(Entorno.PRUEBAS, null, false).toString()).doesNotContain(AeatSimulada.CLAVE);
    }

    @Test
    void direccionDeCotejo() {
        assertThat(FacturaPdf.urlCotejo(Entorno.PRODUCCION, "89890001K", "12345678&G33", LocalDate.of(2024, 1, 1),
                new BigDecimal("241.4"))).isEqualTo("https://www2.agenciatributaria.gob.es/wlpl/TIKE-CONT/ValidarQR"
                        + "?nif=89890001K&numserie=12345678%26G33&fecha=01-01-2024&importe=241.40");
    }

    private static PropiedadesFacturacion propiedades(Entorno entorno, String url, boolean sello) {
        return new PropiedadesFacturacion(true, entorno, url, sello, AeatSimulada.certificado().toString(),
                AeatSimulada.CLAVE, PRODUCTOR, "MW", "1.0");
    }
}

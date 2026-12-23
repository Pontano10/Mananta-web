package es.mananta.facturacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsExchange;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;

import es.mananta.AeatSimulada;
import es.mananta.facturacion.RespuestaAeat.EnvioNoProcesado;
import es.mananta.facturacion.api.EstadoEnvioFactura;

/** Envío por HTTPS con certificado de cliente, y lectura de las respuestas de la AEAT (S43). */
class ClienteAeatTest {

    private static final String REGISTRO = """
            <sf:RegistroAlta xmlns:sf="x"><sf:IDEmisorFactura>G14000002</sf:IDEmisorFactura><sf:NumSerieFactura>F-1\
            </sf:NumSerieFactura><sf:FechaExpedicionFactura>01-01-2026</sf:FechaExpedicionFactura></sf:RegistroAlta>""";
    private static final AeatSimulada.Mensaje MENSAJE =
            new AeatSimulada.Mensaje("<sf:NIF>G14000002</sf:NIF>" + REGISTRO);

    private HttpsServer servidor;
    private TrustManager[] confianza;
    private final AtomicReference<String> cliente = new AtomicReference<>();
    private volatile AeatSimulada.Respuesta respuesta;

    @BeforeEach
    void servidorQuePideCertificado() throws Exception {
        KeyStore almacen = KeyStore.getInstance("PKCS12");
        try (InputStream e = Files.newInputStream(AeatSimulada.certificado())) {
            almacen.load(e, AeatSimulada.CLAVE.toCharArray());
        }
        KeyStore autoridades = KeyStore.getInstance(KeyStore.getDefaultType());
        autoridades.load(null, null);
        autoridades.setCertificateEntry("ca", almacen.getCertificate("mananta"));
        TrustManagerFactory t = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        t.init(autoridades);
        confianza = t.getTrustManagers();
        KeyManagerFactory k = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        k.init(almacen, AeatSimulada.CLAVE.toCharArray());
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(k.getKeyManagers(), confianza, null);
        servidor = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        servidor.setHttpsConfigurator(new HttpsConfigurator(tls) {
            @Override
            public void configure(HttpsParameters p) {
                SSLParameters s = tls.getDefaultSSLParameters();
                s.setNeedClientAuth(true);
                p.setSSLParameters(s);
            }
        });
        servidor.createContext("/", i -> {
            cliente.set(((HttpsExchange) i).getSSLSession().getPeerPrincipal().getName());
            i.getRequestBody().readAllBytes();
            byte[] cuerpo = respuesta.cuerpo().getBytes(StandardCharsets.UTF_8);
            i.sendResponseHeaders(respuesta.estado(), cuerpo.length);
            i.getResponseBody().write(cuerpo);
            i.close();
        });
        servidor.start();
    }

    @AfterEach
    void parar() {
        servidor.stop(0);
    }

    private ClienteAeat aeat() {
        return new ClienteAeat(URI.create("https://localhost:" + servidor.getAddress().getPort() + "/"),
                AeatSimulada.certificado().toString(), AeatSimulada.CLAVE, confianza);
    }

    @Test
    void presentaElCertificadoYLeeLaRespuesta() throws Exception {
        respuesta = AeatSimulada.todoCorrecto(MENSAJE);
        EsquemasAeat.validar(respuesta.cuerpo());
        RespuestaAeat r = aeat().enviar("<x/>");
        assertThat(cliente.get()).contains("CN=localhost");
        assertThat(r.csv()).isEqualTo("A-PRUEBA123");
        assertThat(r.espera()).isEqualTo(60);
        assertThat(r.lineas()).singleElement().satisfies(l -> {
            assertThat(l.numero()).isEqualTo("F-1");
            assertThat(l.anulacion()).isFalse();
            assertThat(l.estado()).isEqualTo(EstadoEnvioFactura.ACEPTADO);
        });
    }

    @Test
    void tapaLosNifDeLosErrores() throws Exception {
        respuesta = AeatSimulada.respuesta(MENSAJE, "Incorrecto", "<sfR:CodigoErrorRegistro>1110</sfR:CodigoErrorRegistro>"
                + "<sfR:DescripcionErrorRegistro>El NIF 12345678Z no está en el censo</sfR:DescripcionErrorRegistro>");
        EsquemasAeat.validar(respuesta.cuerpo());
        assertThat(aeat().enviar("<x/>").lineas().getFirst().error()).isEqualTo("El NIF *** no está en el censo");
    }

    @Test
    void unFalloSoapUnaRespuestaRaraYUnErrorDelServidor() {
        respuesta = new AeatSimulada.Respuesta(500, """
                <env:Envelope xmlns:env="http://schemas.xmlsoap.org/soap/envelope/"><env:Body><env:Fault>\
                <faultcode>env:Client</faultcode><faultstring>Codigo[4102].El XML no cumple el esquema</faultstring>\
                </env:Fault></env:Body></env:Envelope>""");
        assertThatThrownBy(() -> aeat().enviar("<x/>")).isInstanceOf(EnvioNoProcesado.class).hasMessageContaining("4102");
        respuesta = new AeatSimulada.Respuesta(200, "<!DOCTYPE x [<!ENTITY a SYSTEM \"file:///etc/passwd\">]><x>&a;</x>");
        assertThatThrownBy(() -> aeat().enviar("<x/>")).isInstanceOf(EnvioNoProcesado.class)
                .hasMessage("La respuesta de Hacienda no se entiende.");
        respuesta = new AeatSimulada.Respuesta(503, "no");
        assertThatThrownBy(() -> aeat().enviar("<x/>")).isInstanceOf(IOException.class);
    }

    @Test
    void sinConfianzaEnElServidorNoSeEnviaNada() {
        ClienteAeat estricto = new ClienteAeat(URI.create("https://localhost:" + servidor.getAddress().getPort() + "/"),
                AeatSimulada.certificado().toString(), AeatSimulada.CLAVE, null);
        assertThatThrownBy(() -> estricto.enviar("<x/>")).isInstanceOf(IOException.class);
        assertThat(cliente.get()).isNull();
    }
}

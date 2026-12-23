package es.mananta.facturacion;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.Duration;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import es.mananta.facturacion.RespuestaAeat.EnvioNoProcesado;

/**
 * Servicio web de VeriFactu de la AEAT (S43): SOAP 1.1 con el certificado de Mananta como cliente. Solo existe con la
 * facturación encendida; un certificado que no se puede abrir impide arrancar.
 */
@Component
@ConditionalOnProperty(name = "mananta.facturacion.habilitada", havingValue = "true")
class ClienteAeat {

    private static final Duration ESPERA_CONEXION = Duration.ofSeconds(15);
    private static final Duration ESPERA_RESPUESTA = Duration.ofSeconds(90);

    private final URI direccion;
    private final HttpClient http;

    @Autowired
    ClienteAeat(PropiedadesFacturacion propiedades) {
        this(propiedades.direccionEnvio(), propiedades.certificado(), propiedades.clave(), null);
    }

    /** {@code confianza}: autoridades del servidor; nulo para las del sistema (las pruebas dan las suyas). */
    ClienteAeat(URI direccion, String certificado, String clave, TrustManager[] confianza) {
        this.direccion = direccion;
        this.http = HttpClient.newBuilder().connectTimeout(ESPERA_CONEXION).version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER).sslContext(contexto(certificado, clave, confianza)).build();
    }

    private static SSLContext contexto(String certificado, String clave, TrustManager[] confianza) {
        try (InputStream entrada = Files.newInputStream(Path.of(certificado))) {
            KeyStore almacen = KeyStore.getInstance("PKCS12");
            almacen.load(entrada, clave.toCharArray());
            KeyManagerFactory claves = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            claves.init(almacen, clave.toCharArray());
            SSLContext contexto = SSLContext.getInstance("TLS");
            contexto.init(claves.getKeyManagers(), confianza, null);
            return contexto;
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo abrir el certificado de MANANTA_FACTURACION_CERTIFICADO", e);
        }
    }

    /** Envía el mensaje. {@link IOException}: no se sabe si llegó; hay que repetirlo. */
    RespuestaAeat enviar(String mensaje) throws IOException, EnvioNoProcesado {
        HttpRequest peticion = HttpRequest.newBuilder(direccion).timeout(ESPERA_RESPUESTA)
                .header("Content-Type", "text/xml; charset=utf-8").header("SOAPAction", "\"\"")
                .POST(HttpRequest.BodyPublishers.ofString(mensaje, StandardCharsets.UTF_8)).build();
        HttpResponse<byte[]> respuesta;
        try {
            respuesta = http.send(peticion, HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Envío interrumpido", e);
        }
        // Un fallo SOAP llega con 500 y su explicación en el cuerpo.
        if (respuesta.statusCode() != 200 && respuesta.statusCode() != 500) {
            throw new IOException("Hacienda responde " + respuesta.statusCode());
        }
        return RespuestaAeat.leer(respuesta.body());
    }
}

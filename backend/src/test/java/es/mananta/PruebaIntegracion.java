package es.mananta;

import java.net.URI;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.postgresql.PostgreSQLContainer;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Base de las pruebas de integración: contexto completo contra un PostgreSQL 18 real, SeaweedFS (S3)
 * y Mailpit (SMTP), compartidos por todas las clases de prueba (se arrancan una vez por ejecución), y
 * un auth-server simulado.
 *
 * <p>Las tareas programadas no se ejecutan solas: las pruebas llaman a cada tarea cuando la necesitan.
 */
@SpringBootTest
@AutoConfigureMockMvc
// Encendida para que la recorran las pruebas comunes; apagada (como se entrega) se prueba en FacturacionApagadaIT.
@TestPropertySource(properties = "mananta.facturacion.habilitada=true")
public abstract class PruebaIntegracion {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    /** Mismas versiones que deploy/dev/compose.yaml. */
    protected static final String S3_CLAVE = "prueba";
    protected static final String S3_SECRETO = "secreto-solo-de-prueba";
    protected static final String S3_BUCKET = "mananta-pruebas";

    @SuppressWarnings("resource")
    static final GenericContainer<?> S3 = new GenericContainer<>("chrislusf/seaweedfs:4.57")
            .withCopyToContainer(Transferable.of("""
                    {"identities":[{"name":"mananta","credentials":[{"accessKey":"%s","secretKey":"%s"}],
                      "actions":["Admin","Read","Write","List","Tagging"]}]}
                    """.formatted(S3_CLAVE, S3_SECRETO)), "/etc/s3.json")
            .withCommand("server", "-dir=/data", "-s3", "-s3.config=/etc/s3.json")
            .withExposedPorts(8333)
            .waitingFor(Wait.forHttp("/healthz").forPort(8333).withStartupTimeout(Duration.ofMinutes(2)));

    /** Mailpit con «chaos» activo para provocar rechazos SMTP desde las pruebas. */
    @SuppressWarnings("resource")
    protected static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.34.1")
            .withCommand("--enable-chaos")
            .withExposedPorts(1025, 8025)
            .waitingFor(Wait.forHttp("/api/v1/info").forPort(8025));

    /** auth-server simulado, compartido por todas las pruebas (ver {@link ServidorOidcSimulado}). */
    protected static final ServidorOidcSimulado AUTH = new ServidorOidcSimulado();

    /** Servicio de VeriFactu simulado (S43): las pruebas nunca llaman a la AEAT. */
    protected static final AeatSimulada AEAT = new AeatSimulada();

    static {
        POSTGRES.start();
        S3.start();
        MAILPIT.start();
        crearBucket();
    }

    @DynamicPropertySource
    static void servicios(DynamicPropertyRegistry propiedades) {
        propiedades.add("mananta.auth.emisor", AUTH::emisor);
        propiedades.add("mananta.auth.cliente-id", () -> ServidorOidcSimulado.CLIENTE);
        propiedades.add("mananta.auth.cliente-secreto", () -> ServidorOidcSimulado.SECRETO);
        propiedades.add("mananta.auth.maquina.cliente-id", () -> ServidorOidcSimulado.CLIENTE_MAQUINA);
        propiedades.add("mananta.auth.maquina.cliente-secreto", () -> ServidorOidcSimulado.SECRETO_MAQUINA);
        propiedades.add("mananta.auth.webhook.secreto", () -> SECRETO_WEBHOOK);
        // Tablas solo de pruebas (recurso de ejemplo del kit de acceso cruzado).
        propiedades.add("spring.flyway.locations", () -> "classpath:db/migration,classpath:db/prueba");

        propiedades.add("mananta.ficheros.s3.endpoint", PruebaIntegracion::urlS3);
        propiedades.add("mananta.ficheros.s3.access-key", () -> S3_CLAVE);
        propiedades.add("mananta.ficheros.s3.secret-key", () -> S3_SECRETO);
        propiedades.add("mananta.ficheros.s3.bucket", () -> S3_BUCKET);

        propiedades.add("sendmail.smtp.host", MAILPIT::getHost);
        propiedades.add("sendmail.smtp.port", () -> MAILPIT.getMappedPort(1025));
        // Las pruebas de reintentos provocan fallos seguidos: sin corte, para que no afecte a las demás.
        propiedades.add("sendmail.circuit-breaker.enabled", () -> false);
        propiedades.add("mananta.correo.remitente", () -> "no-reply@mananta.test");
        propiedades.add("mananta.tareas.programadas", () -> false);
        // Claves aleatorias en cada ejecución: dos versiones (la activa es v2) para probar la rotación.
        propiedades.add("mananta.facturacion.entorno", () -> "PRUEBAS");
        propiedades.add("mananta.facturacion.url-envio", AEAT::url);
        propiedades.add("mananta.facturacion.certificado", () -> AeatSimulada.certificado().toString());
        propiedades.add("mananta.facturacion.clave", () -> AeatSimulada.CLAVE);
        propiedades.add("mananta.facturacion.id-sistema", () -> "MW");
        propiedades.add("mananta.facturacion.version", () -> "1.0");
        propiedades.add("mananta.facturacion.productor.nombre", () -> "Productor de Prueba SL");
        propiedades.add("mananta.facturacion.productor.nif", () -> "B12345674");
        propiedades.add("mananta.facturacion.productor.direccion", () -> "Calle Prueba 1, 14500 Puente Genil");
        propiedades.add("mananta.facturacion.productor.fecha", () -> "2026-01-01");
        propiedades.add("mananta.facturacion.productor.lugar", () -> "Puente Genil");
        propiedades.add("mananta.cifrado.claves", () -> "v1=" + CLAVE_V1 + ",v2=" + CLAVE_V2);
        propiedades.add("mananta.cifrado.activa", () -> "v2");
        propiedades.add("mananta.cifrado.clave-huella", () -> CLAVE_HUELLA);
    }

    protected static final String CLAVE_V1 = claveAleatoria();
    protected static final String CLAVE_V2 = claveAleatoria();
    protected static final String CLAVE_HUELLA = claveAleatoria();
    /** Secreto del webhook de eventos de auth-server, aleatorio en cada ejecución. */
    protected static final String SECRETO_WEBHOOK = "whsec_" + claveAleatoria();

    /** Clave de 256 bits en Base64, generada para la ejecución: nunca una clave real. */
    protected static String claveAleatoria() {
        byte[] clave = new byte[32];
        new java.security.SecureRandom().nextBytes(clave);
        return java.util.Base64.getEncoder().encodeToString(clave);
    }

    @Autowired
    protected MockMvc mvc;

    protected static String urlS3() {
        return "http://" + S3.getHost() + ":" + S3.getMappedPort(8333);
    }

    /** API HTTP de Mailpit (bandeja y «chaos»). */
    protected static URI urlMailpit(String ruta) {
        return URI.create("http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025) + ruta);
    }

    /** SeaweedFS tarda unos segundos en aceptar escrituras después de estar «sano». */
    private static void crearBucket() {
        try (S3Client cliente = S3Client.builder()
                .endpointOverride(URI.create(urlS3()))
                .region(Region.EU_SOUTH_2)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(S3_CLAVE, S3_SECRETO)))
                .forcePathStyle(true)
                .build()) {
            RuntimeException ultimo = null;
            for (int intento = 0; intento < 60; intento++) {
                try {
                    cliente.createBucket(peticion -> peticion.bucket(S3_BUCKET));
                    return;
                } catch (software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException e) {
                    return;
                } catch (RuntimeException e) {
                    ultimo = e;
                    esperar();
                }
            }
            throw new IllegalStateException("No se pudo crear el bucket de pruebas", ultimo);
        }
    }

    private static void esperar() {
        try {
            Thread.sleep(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}

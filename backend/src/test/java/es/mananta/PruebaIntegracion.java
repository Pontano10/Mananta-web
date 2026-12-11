package es.mananta;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base de las pruebas de integración: contexto completo contra un PostgreSQL 18 real, compartido por
 * todas las clases de prueba (se arranca una vez por ejecución), y un auth-server simulado.
 */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class PruebaIntegracion {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    /** auth-server simulado, compartido por todas las pruebas (ver {@link ServidorOidcSimulado}). */
    protected static final ServidorOidcSimulado AUTH = new ServidorOidcSimulado();

    /** Claves de cifrado inventadas para cada ejecución (S06): v1 antigua y v2 activa. */
    public static final String CLAVE_V1 = claveAleatoria();
    public static final String CLAVE_V2 = claveAleatoria();
    public static final String CLAVE_HUELLA = claveAleatoria();

    static {
        POSTGRES.start();
    }

    private static String claveAleatoria() {
        byte[] clave = new byte[32];
        new java.security.SecureRandom().nextBytes(clave);
        return java.util.Base64.getEncoder().encodeToString(clave);
    }

    @DynamicPropertySource
    static void authServer(DynamicPropertyRegistry propiedades) {
        propiedades.add("mananta.auth.emisor", AUTH::emisor);
        propiedades.add("mananta.auth.cliente-id", () -> ServidorOidcSimulado.CLIENTE);
        propiedades.add("mananta.auth.cliente-secreto", () -> ServidorOidcSimulado.SECRETO);
        propiedades.add("mananta.cifrado.claves", () -> "1:" + CLAVE_V1 + ",2:" + CLAVE_V2);
        propiedades.add("mananta.cifrado.clave-activa", () -> "2");
        propiedades.add("mananta.cifrado.clave-huella", () -> CLAVE_HUELLA);
        // Tablas solo de pruebas (recurso de ejemplo del kit de acceso cruzado).
        propiedades.add("spring.flyway.locations", () -> "classpath:db/migration,classpath:db/prueba");
    }

    @Autowired
    protected MockMvc mvc;
}

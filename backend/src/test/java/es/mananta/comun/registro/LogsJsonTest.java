package es.mananta.comun.registro;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;

/**
 * Con la configuración de producción cada línea de log es JSON (ECS) y lleva el identificador de
 * petición, y el filtro de datos sensibles sigue activo (S06). Configura Logback como lo hace Spring
 * Boot al arrancar y lo deja como estaba al terminar.
 */
@ExtendWith(OutputCaptureExtension.class)
class LogsJsonTest {

    private final LoggingSystem sistema = LoggingSystem.get(getClass().getClassLoader());

    @AfterEach
    void restaurar() {
        configurar(new MockEnvironment());
    }

    @Test
    void produccionEscribeLogsJson() throws IOException {
        try (InputStream prod = getClass().getResourceAsStream("/application-prod.yaml")) {
            String texto = new String(prod.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(texto).containsPattern("structured:\\s+format:\\s+console: ecs");
        }
    }

    @Test
    void cadaLineaEsJsonConElIdentificadorDePeticionYSinCredenciales(CapturedOutput salida) {
        configurar(new MockEnvironment().withProperty("logging.structured.format.console", "ecs"));
        Logger log = LoggerFactory.getLogger("es.mananta.prueba.json");

        MDC.put(FiltroIdentificadorPeticion.CLAVE_MDC, "json-12345678");
        try {
            log.info("Línea de prueba {}", 42);
            log.info("Authorization: Bearer abcdefghijklmnop");
        } finally {
            MDC.remove(FiltroIdentificadorPeticion.CLAVE_MDC);
        }

        String linea = salida.getOut().lines().filter(texto -> texto.contains("Línea de prueba 42"))
                .findFirst().orElseThrow();
        assertThat(linea).startsWith("{").endsWith("}")
                .contains("\"peticion\":\"json-12345678\"")
                .contains("\"log\":{\"level\":\"INFO\"");
        assertThat(salida.getOut()).doesNotContain("abcdefghijklmnop");
    }

    private void configurar(MockEnvironment entorno) {
        entorno.setProperty("spring.application.name", "mananta");
        sistema.cleanUp();
        sistema.beforeInitialize();
        sistema.initialize(new LoggingInitializationContext(entorno), null, null);
        InstaladorFiltroRegistro.instalar();
    }
}

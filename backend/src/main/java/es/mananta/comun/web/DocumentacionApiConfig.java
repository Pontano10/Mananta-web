package es.mananta.comun.web;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;

/** Metadatos de la documentación OpenAPI. Solo se publica con {@code springdoc.api-docs.enabled=true}. */
@Configuration
public class DocumentacionApiConfig {

    @Bean
    OpenAPI documentacionApi() {
        return new OpenAPI().info(new Info()
                .title("Mananta web — API")
                .description("API de gestión de corporaciones y cofradías. Errores en formato "
                        + "ProblemDetail (RFC 9457) con la propiedad `error` como código estable.")
                .version("0.1.0"));
    }
}

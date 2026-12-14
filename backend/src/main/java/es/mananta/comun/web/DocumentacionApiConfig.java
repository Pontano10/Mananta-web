package es.mananta.comun.web;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;

import es.mananta.comun.error.CodigoError;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;

/**
 * Metadatos de la documentación OpenAPI y catálogo de errores (esquema {@value #ESQUEMA_PROBLEMA}).
 * Solo se publica con {@code springdoc.api-docs.enabled=true}.
 */
@Configuration
public class DocumentacionApiConfig {

    static final String ESQUEMA_PROBLEMA = "Problema";

    @Bean
    OpenAPI documentacionApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Mananta web — API")
                        .description("API de gestión de corporaciones y cofradías. Errores en formato "
                                + "ProblemDetail (RFC 9457) con la propiedad `error` como código estable "
                                + "(esquema `" + ESQUEMA_PROBLEMA + "`). Cada respuesta lleva la cabecera "
                                + "`X-Request-Id` para localizar la petición en los logs.\n\n"
                                + catalogo())
                        .version("0.1.0"));
    }

    /**
     * Toda operación puede responder con un {@value #ESQUEMA_PROBLEMA} (401, 403, 404, 422…): se declara
     * como respuesta {@code default} para que los clientes generados conozcan el formato y los códigos.
     */
    @Bean
    GlobalOpenApiCustomizer respuestaDeErrorComun() {
        return api -> {
            // Aquí y no en el bean OpenAPI: springdoc rehace los componentes a partir de los controladores.
            if (api.getComponents() == null) {
                api.setComponents(new Components());
            }
            api.getComponents().addSchemas(ESQUEMA_PROBLEMA, problema());
            if (api.getPaths() == null) {
                return;
            }
            api.getPaths().values().forEach(ruta -> ruta.readOperations().forEach(operacion -> {
                if (operacion.getResponses() == null) {
                    operacion.setResponses(new ApiResponses());
                }
                operacion.getResponses().putIfAbsent("default", new ApiResponse()
                        .description("Error (RFC 9457); ver el catálogo de códigos en la descripción de la API.")
                        .content(new Content().addMediaType(MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                                new io.swagger.v3.oas.models.media.MediaType()
                                        .schema(new Schema<>().$ref("#/components/schemas/" + ESQUEMA_PROBLEMA)))));
            }));
        };
    }

    /** Tabla Markdown con todos los códigos de error, su estado HTTP y su significado. */
    static String catalogo() {
        return "| Código `error` | HTTP | Significado |\n|---|---|---|\n" + Arrays.stream(CodigoError.values())
                .map(c -> "| `" + c.codigo() + "` | " + c.estado().value() + " | " + c.mensaje() + " |")
                .collect(Collectors.joining("\n"));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Schema<?> problema() {
        StringSchema error = new StringSchema();
        error.description("Código estable del error. El cliente decide por él, nunca por el texto.");
        error.setEnum(Arrays.stream(CodigoError.values()).map(CodigoError::codigo).toList());
        ObjectSchema campo = new ObjectSchema();
        campo.addProperty("campo", new StringSchema().description("Nombre del campo."));
        campo.addProperty("mensaje", new StringSchema().description("Qué falla en ese campo."));
        Schema campos = new ArraySchema()
                .items(campo)
                .description("Errores de validación por campo (solo con `validacion`).");
        ObjectSchema problema = new ObjectSchema();
        problema.description("Error de la API (RFC 9457).");
        problema.addProperty("type", new StringSchema().description("URI del tipo de problema."));
        problema.addProperty("title", new StringSchema().description("Resumen legible."));
        problema.addProperty("status", new IntegerSchema().description("Estado HTTP."));
        problema.addProperty("detail", new StringSchema().description("Explicación para la persona usuaria."));
        problema.addProperty("instance", new StringSchema().description("Ruta de la petición."));
        problema.addProperty("error", error);
        problema.addProperty("campos", campos);
        problema.setRequired(List.of("status", "error"));
        return problema;
    }
}

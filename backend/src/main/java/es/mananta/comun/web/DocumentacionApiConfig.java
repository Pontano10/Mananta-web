package es.mananta.comun.web;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.Problemas;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;

/**
 * Metadatos de la documentación OpenAPI y catálogo de errores: el esquema {@value #ESQUEMA_PROBLEMA}
 * enumera todos los {@link CodigoError} y cada operación lo declara como respuesta de error. Solo se
 * publica con {@code springdoc.api-docs.enabled=true}.
 */
@Configuration
public class DocumentacionApiConfig {

    static final String ESQUEMA_PROBLEMA = "Problema";

    private static final String TIPO_PROBLEMA = "application/problem+json";

    @Bean
    OpenAPI documentacionApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Mananta web — API")
                        .description("API de gestión de corporaciones y cofradías. Errores en formato "
                                + "ProblemDetail (RFC 9457) con la propiedad `error` como código estable; "
                                + "los clientes deciden por ese código, nunca por el texto.\n\n"
                                + tablaCodigos())
                        .version("0.1.0"));
    }

    /**
     * Añade el esquema común de error y lo declara en toda operación. Va en un customizer porque springdoc
     * sustituye los componentes del bean {@link OpenAPI} por los que calcula.
     */
    @Bean
    OpenApiCustomizer respuestasDeError() {
        return api -> {
            if (api.getComponents() == null) {
                api.setComponents(new Components());
            }
            api.getComponents().addSchemas(ESQUEMA_PROBLEMA, esquemaProblema());
            if (api.getPaths() == null) {
                return;
            }
            ApiResponse error = new ApiResponse()
                    .description("Error: ProblemDetail con el código estable `error` (ver el catálogo)")
                    .content(new Content().addMediaType(TIPO_PROBLEMA,
                            new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + ESQUEMA_PROBLEMA))));
            api.getPaths().values().forEach(ruta -> ruta.readOperations().forEach(operacion -> {
                if (operacion.getResponses() != null) {
                    operacion.getResponses().putIfAbsent("default", error);
                }
            }));
        };
    }

    private static Schema<?> esquemaProblema() {
        List<String> codigos = Arrays.stream(CodigoError.values()).map(CodigoError::codigo).toList();
        StringSchema error = new StringSchema();
        error.setEnum(codigos);
        error.description("Código estable del error");
        ObjectSchema campo = new ObjectSchema();
        campo.addProperty("campo", new StringSchema().description("Campo inválido"));
        campo.addProperty("mensaje", new StringSchema().description("Qué le pasa"));
        return new ObjectSchema()
                .description("Error de la API (RFC 9457)")
                .addProperty("title", new StringSchema())
                .addProperty("status", new IntegerSchema())
                .addProperty("detail", new StringSchema().description("Texto para mostrar a la persona"))
                .addProperty(Problemas.PROPIEDAD_ERROR, error)
                .addProperty(Problemas.PROPIEDAD_CAMPOS, new ArraySchema().items(campo)
                        .description("Solo en `validacion` (422): campos con error"))
                .addProperty(Problemas.PROPIEDAD_PETICION, new StringSchema()
                        .description("Solo en `error_interno`: identificador de la petición para soporte"))
                .required(List.of("status", Problemas.PROPIEDAD_ERROR));
    }

    private static String tablaCodigos() {
        return Arrays.stream(CodigoError.values())
                .map(codigo -> "| `" + codigo.codigo() + "` | " + codigo.estado().value() + " | " + codigo.mensaje() + " |")
                .collect(Collectors.joining("\n", "| Código | HTTP | Significado |\n|---|---|---|\n", ""));
    }
}

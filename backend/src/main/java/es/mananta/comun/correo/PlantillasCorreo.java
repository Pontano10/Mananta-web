package es.mananta.comun.correo;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.messageresolver.StandardMessageResolver;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/**
 * Plantillas de correo con Thymeleaf (solo el motor, sin Spring MVC). Cada correo tiene una versión
 * HTML y otra de texto en {@code resources/correo/}; las dos se insertan en el marco común
 * ({@code marco.html} y {@code marco.txt}) con el nombre, el color y el logotipo de la entidad.
 *
 * <p>Los textos fijos están en {@code correo/mensajes.properties} para poder traducirlos. Las variables
 * se escapan siempre en el HTML ({@code th:text}).
 */
@Component
class PlantillasCorreo {

    private static final Pattern NOMBRE_PLANTILLA = Pattern.compile("^[a-z][a-z0-9-]*$");
    private static final Locale ESPANOL = Locale.forLanguageTag("es");

    private final TemplateEngine html;
    private final TemplateEngine texto;
    private final Properties mensajes;

    PlantillasCorreo() {
        this.mensajes = mensajes();
        this.html = motor(TemplateMode.HTML, ".html", mensajes);
        this.texto = motor(TemplateMode.TEXT, ".txt", mensajes);
    }

    /** Cuerpo del correo en HTML y en texto. */
    record Renderizado(String html, String texto) {
    }

    Renderizado renderizar(String plantilla, Map<String, Object> variables, MarcaCorreo marca) {
        if (!NOMBRE_PLANTILLA.matcher(plantilla).matches() || plantilla.equals("marco")) {
            throw new IllegalArgumentException("Nombre de plantilla no válido: " + plantilla);
        }
        Map<String, Object> datos = new HashMap<>(variables);
        datos.put("nombreEntidad", marca.nombre());
        datos.put("colorPrimario", marca.colorPrimario());
        datos.put("logotipoUrl", marca.logotipoUrl());
        datos.put("responderA", marca.responderA());

        String contenidoHtml = html.process(plantilla, contexto(datos));
        String contenidoTexto = texto.process(plantilla, contexto(datos));

        Map<String, Object> marco = new HashMap<>(datos);
        marco.put("contenido", contenidoHtml);
        String cuerpoHtml = html.process("marco", contexto(marco));
        marco.put("contenido", contenidoTexto.strip());
        String cuerpoTexto = texto.process("marco", contexto(marco));
        return new Renderizado(cuerpoHtml, cuerpoTexto);
    }

    /** Texto fijo de {@code correo/mensajes.properties} con sus parámetros (p. ej. un asunto). */
    String texto(String clave, Object... parametros) {
        String patron = mensajes.getProperty(clave);
        if (patron == null) {
            throw new IllegalArgumentException("Falta el texto de correo " + clave);
        }
        return new MessageFormat(patron, ESPANOL).format(parametros);
    }

    private static Context contexto(Map<String, Object> variables) {
        return new Context(ESPANOL, variables);
    }

    private static TemplateEngine motor(TemplateMode modo, String sufijo, Properties mensajes) {
        ClassLoaderTemplateResolver resolutor = new ClassLoaderTemplateResolver();
        resolutor.setPrefix("correo/");
        resolutor.setSuffix(sufijo);
        resolutor.setTemplateMode(modo);
        resolutor.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resolutor.setCheckExistence(true);
        resolutor.setCacheable(true);

        StandardMessageResolver textos = new StandardMessageResolver();
        textos.setDefaultMessages(mensajes);

        TemplateEngine motor = new TemplateEngine();
        motor.setTemplateResolver(resolutor);
        motor.setMessageResolver(textos);
        return motor;
    }

    private static Properties mensajes() {
        Properties mensajes = new Properties();
        try (Reader lector = new InputStreamReader(
                PlantillasCorreo.class.getClassLoader().getResourceAsStream("correo/mensajes.properties"),
                StandardCharsets.UTF_8)) {
            mensajes.load(lector);
            return mensajes;
        } catch (IOException e) {
            throw new UncheckedIOException("No se pueden leer los textos de los correos", e);
        }
    }
}

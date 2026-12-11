package es.mananta.comun.correo;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Correo que un módulo quiere enviar en nombre de la entidad activa.
 *
 * @param para      dirección del destinatario
 * @param asunto    asunto, sin saltos de línea
 * @param plantilla nombre de la plantilla en {@code resources/correo/} (sin extensión); hacen falta
 *                  {@code <plantilla>.html} y {@code <plantilla>.txt}
 * @param variables datos de la plantilla; se escapan siempre en el HTML
 * @param adjuntos  ficheros de la entidad activa que se adjuntan
 */
public record CorreoNuevo(String para, String asunto, String plantilla, Map<String, Object> variables,
        List<UUID> adjuntos) {

    public CorreoNuevo {
        Objects.requireNonNull(para, "para");
        Objects.requireNonNull(asunto, "asunto");
        Objects.requireNonNull(plantilla, "plantilla");
        variables = variables == null ? Map.of() : Map.copyOf(variables);
        adjuntos = adjuntos == null ? List.of() : List.copyOf(adjuntos);
    }

    public CorreoNuevo(String para, String asunto, String plantilla, Map<String, Object> variables) {
        this(para, asunto, plantilla, variables, List.of());
    }
}

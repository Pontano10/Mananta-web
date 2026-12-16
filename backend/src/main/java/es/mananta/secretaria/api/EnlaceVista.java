package es.mananta.secretaria.api;

import java.time.LocalDate;
import java.util.List;

import es.mananta.entidad.api.TipoEntidad;

/**
 * Página pública de un enlace de envío (S26): la entidad, el saludo con el nombre de pila, el mensaje, la
 * caducidad y los elementos. Ningún otro dato personal.
 */
public record EnlaceVista(String entidad, TipoEntidad tipoEntidad, String nombreSede, String colorPrimario,
        String nombre, String asunto, String mensaje, LocalDate caducaEl, List<ElementoEnlaceVista> elementos) {
}

package es.mananta.acceso.api;

import java.util.List;

/** Una página del listado de usuarios de la entidad. {@code pagina} empieza en 0. */
public record PaginaUsuarios(List<UsuarioEntidad> elementos, int pagina, int tamano, long total) {
}

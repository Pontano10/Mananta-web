package es.mananta.tesoreria.api;

import java.util.List;

/** Una página de proveedores, por nombre. */
public record PaginaProveedores(List<ProveedorVista> elementos, int pagina, int tamano, long total) {
}

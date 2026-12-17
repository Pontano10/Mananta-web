package es.mananta.tesoreria.api;

import java.util.List;

/** Historial de ficheros de devoluciones, más recientes primero. */
public record PaginaImportacionesDevolucion(List<ImportacionDevoluciones> elementos, int pagina, int tamano,
        long total) {
}

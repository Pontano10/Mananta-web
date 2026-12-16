package es.mananta.documentos.api;

import java.util.List;

/** Página de documentos de Gestión (S23). */
public record PaginaDocumentos(List<DocumentoResumen> elementos, int pagina, int tamano, long total) {
}

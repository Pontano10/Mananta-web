package es.mananta.documentos.api;

import java.util.List;

/** Página de documentos del portal (S23). */
public record PaginaDocumentosPortal(List<DocumentoPortal> elementos, int pagina, int tamano, long total) {
}

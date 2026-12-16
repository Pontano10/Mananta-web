package es.mananta.documentos.api;

/**
 * Quién ve un documento (S23). {@code INTERNO}: solo Gestión (quien tenga {@code DOCUMENTOS:VER}); el resto
 * sale en el portal: {@code SOLO_CARGOS} a quien tenga algún perfil distinto de Hermano, {@code TODOS} a
 * cualquier persona con membresía activa y {@code SELECCION} a los perfiles y hermanos elegidos.
 */
public enum VisibilidadDocumento {
    INTERNO, SOLO_CARGOS, TODOS, SELECCION;

    public boolean enPortal() {
        return this != INTERNO;
    }
}

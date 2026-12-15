package es.mananta.calendario.api;

/** Quién ve un evento en el portal (S22). */
public enum VisibilidadEvento {
    /** Toda persona con membresía activa en la entidad. */
    TODOS,
    /** Solo quien tiene en la entidad algún perfil distinto de Hermano (base, cargo o personalizado). */
    SOLO_CARGOS
}

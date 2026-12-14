package es.mananta.acceso.api;

/** Tipos de perfil (ADR-0004). */
public enum TipoPerfil {
    /** Administrador, Presidencia (Cofrade Mayor en cofradía), Tesorería, Secretaría y Hermano. */
    BASE,
    /** Cargos predefinidos del tipo de entidad; el Administrador los puede editar. */
    CARGO,
    /** Creado por el Administrador (S12). */
    PERSONALIZADO
}

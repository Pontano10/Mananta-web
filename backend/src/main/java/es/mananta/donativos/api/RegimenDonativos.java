package es.mananta.donativos.api;

/**
 * Régimen fiscal de la entidad, que decide el texto del certificado: entidad de la Iglesia Católica (art. 16 y DA 9.ª
 * de la Ley 49/2002), entidad acogida al régimen fiscal especial de la Ley 49/2002, o no acogida (justificante sin
 * mención fiscal).
 */
public enum RegimenDonativos {
    IGLESIA_CATOLICA, LEY_49_2002, NO_ACOGIDA
}

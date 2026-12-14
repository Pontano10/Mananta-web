package es.mananta.acceso.api;

/** Situación del aviso a auth-server de una invitación. */
public enum EnvioInvitacion {
    /** En cola: se envía en unos segundos (o se reintenta si auth-server no respondió). */
    ENVIANDO,
    /** auth-server la aceptó y mandó el correo a la persona. */
    ENVIADA,
    /** auth-server la rechazó o se agotaron los reintentos; se puede reenviar. */
    FALLIDA,
    /** Se anuló antes de enviarla. */
    NO_ENVIADA
}

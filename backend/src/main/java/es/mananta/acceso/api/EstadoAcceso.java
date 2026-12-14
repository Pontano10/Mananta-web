package es.mananta.acceso.api;

/** Estado de un acceso pendiente (invitación de una persona a una entidad). */
public enum EstadoAcceso {
    /** Invitada; se vincula en su primer login con el correo verificado. */
    PENDIENTE,
    /** La persona entró y ya tiene su membresía. */
    ACEPTADO,
    /** Anulada a mano (o reenviada: la anterior queda anulada). */
    ANULADO,
    /** Pasó el plazo sin que la persona entrara. */
    CADUCADO
}

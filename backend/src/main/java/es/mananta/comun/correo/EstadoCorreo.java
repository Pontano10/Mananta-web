package es.mananta.comun.correo;

/** Estado de un correo en la cola de salida. */
public enum EstadoCorreo {
    /** En cola, esperando su próximo intento. */
    PENDIENTE,
    /** Lo está enviando una instancia. */
    ENVIANDO,
    /** El servidor SMTP lo ha aceptado. */
    ENVIADO,
    /** Rechazado de forma definitiva o agotados los intentos. */
    FALLIDO
}

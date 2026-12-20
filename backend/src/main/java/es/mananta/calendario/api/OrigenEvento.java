package es.mananta.calendario.api;

/** Quién creó un evento (S24). Los que no son manuales solo se cambian desde su origen. */
public enum OrigenEvento {
    /** Creado en el calendario por una persona. */
    MANUAL,
    /** Creado por una convocatoria de Secretaría: se cambia y se cancela con ella. */
    CONVOCATORIA,
    /** Reserva aprobada de un espacio (S37): «ocupado», sin datos de quien reserva; se retira al cancelarla. */
    RESERVA
}

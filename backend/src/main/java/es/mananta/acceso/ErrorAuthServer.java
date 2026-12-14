package es.mananta.acceso;

import java.time.Duration;

/**
 * Respuesta de error de la API de máquina de auth-server, o fallo de red ({@code estado} 0). Lleva el
 * código estable del cuerpo ({@code {"error":"…"}}) y, en los {@code 429}, la espera de
 * {@code Retry-After}. Nunca lleva el cuerpo completo ni datos personales.
 */
class ErrorAuthServer extends RuntimeException {

    private final int estado;
    private final String codigo;
    private final Duration reintentarTras;

    ErrorAuthServer(int estado, String codigo, Duration reintentarTras) {
        super("auth-server respondió " + estado + " " + codigo);
        this.estado = estado;
        this.codigo = codigo;
        this.reintentarTras = reintentarTras;
    }

    static ErrorAuthServer deRed(Exception causa) {
        ErrorAuthServer error = new ErrorAuthServer(0, "sin_conexion", null);
        error.initCause(causa);
        return error;
    }

    int estado() {
        return estado;
    }

    String codigo() {
        return codigo;
    }

    /** Espera pedida por auth-server ({@code Retry-After}), o {@code null}. */
    Duration reintentarTras() {
        return reintentarTras;
    }

    /** Fallo pasajero: red, {@code 408}, {@code 429} o {@code 5xx}. El resto no cambia al reintentar. */
    boolean reintentable() {
        return estado == 0 || estado == 408 || estado == 429 || estado >= 500;
    }
}

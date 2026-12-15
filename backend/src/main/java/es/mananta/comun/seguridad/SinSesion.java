package es.mananta.comun.seguridad;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * El endpoint se usa sin sesión porque se protege de otra forma (firma HMAC, token firmado por
 * auth-server…). La ruta tiene que estar además abierta con {@code permitAll()} en un
 * {@link AjusteSeguridad}: una prueba comprueba que ambas listas coinciden (S14).
 *
 * <p>Úsese lo menos posible: el {@code motivo} explica qué protege al endpoint en su lugar.
 */
@Documented
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface SinSesion {

    /** Qué protege al endpoint en lugar de la sesión. */
    String motivo();
}

package es.mananta.comun.seguridad;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * El endpoint exige un permiso de la matriz en la entidad activa (ADR-0004). Lo comprueba
 * {@link InterceptorPermisos} con los permisos efectivos del contexto, que calcula el servidor:
 * <ul>
 *   <li>sin entidad activa → {@code 409 sin_entidad_activa};</li>
 *   <li>sin el permiso → {@code 403 sin_permiso}, auditado.</li>
 * </ul>
 * En un método manda sobre la del controlador.
 */
@Documented
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequierePermiso {

    Modulo modulo();

    NivelPermiso nivel();
}

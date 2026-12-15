package es.mananta.comun.seguridad;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * El endpoint solo exige haber entrado: no depende de la matriz de permisos ni de una entidad activa
 * (por ejemplo {@code GET /api/yo}). Sin sesión, {@code 401 no_autenticado}.
 *
 * <p>Es una de las cuatro declaraciones obligatorias de cada endpoint (S14): {@link RequierePermiso},
 * {@link SoloSuperAdmin}, {@code SoloSesion} o {@link SinSesion}. El {@code motivo} obliga a pensar por
 * qué no hace falta un permiso de la matriz.
 */
@Documented
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface SoloSesion {

    /** Por qué basta con haber entrado. */
    String motivo();
}

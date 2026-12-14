package es.mananta.comun.seguridad;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.security.access.prepost.PreAuthorize;

/**
 * El endpoint o controlador solo lo puede usar el SuperAdmin de Mananta: el rol {@code superadmin} de
 * la aplicación {@code MANANTA} en auth-server, leído del token validado en el login (nunca de la base
 * de datos de Mananta ni del navegador). Cualquier otra persona recibe {@code 403 sin_permiso}, que
 * queda auditado.
 *
 * <p>Además, toda la ruta {@code /api/plataforma/**} exige ese rol en {@link SeguridadConfig}: son dos
 * barreras independientes.
 */
@Documented
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@PreAuthorize("hasRole('" + SoloSuperAdmin.ROL + "')")
public @interface SoloSuperAdmin {

    /** Rol de Spring Security (sin el prefijo {@code ROLE_}). */
    String ROL = "SUPERADMIN";
}

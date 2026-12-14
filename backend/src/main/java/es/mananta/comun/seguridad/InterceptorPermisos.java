package es.mananta.comun.seguridad;

import java.util.Set;

import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import es.mananta.comun.multientidad.ContextoEntidad;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Aplica {@link RequierePermiso}. Los permisos salen siempre del {@link ContextoEntidad}, que abre el
 * filtro de acceso tras validar la membresía: nunca del navegador. La excepción la convierte en
 * {@code ProblemDetail} el manejador común de errores, que además audita el {@code 403}.
 */
public final class InterceptorPermisos implements HandlerInterceptor {

    /** Orden del interceptor: después del de módulos activos (un módulo apagado no existe). */
    public static final int ORDEN = 100;

    @Override
    public boolean preHandle(HttpServletRequest peticion, HttpServletResponse respuesta, Object manejador) {
        if (!(manejador instanceof HandlerMethod metodo)) {
            return true;
        }
        RequierePermiso requisito = requisito(metodo);
        if (requisito == null) {
            return true;
        }
        ContextoEntidad.entidadActivaObligatoria();
        if (!cumple(ContextoEntidad.permisos(), requisito.modulo(), requisito.nivel())) {
            throw new AccessDeniedException("Sin permiso " + requisito.nivel().de(requisito.modulo()));
        }
        return true;
    }

    /** {@code EDITAR} incluye {@code VER}. */
    public static boolean cumple(Set<String> permisos, Modulo modulo, NivelPermiso nivel) {
        if (permisos.contains(NivelPermiso.EDITAR.de(modulo))) {
            return true;
        }
        return nivel == NivelPermiso.VER && permisos.contains(NivelPermiso.VER.de(modulo));
    }

    private static RequierePermiso requisito(HandlerMethod metodo) {
        RequierePermiso enMetodo = AnnotatedElementUtils.findMergedAnnotation(metodo.getMethod(), RequierePermiso.class);
        return enMetodo != null
                ? enMetodo
                : AnnotatedElementUtils.findMergedAnnotation(metodo.getBeanType(), RequierePermiso.class);
    }
}

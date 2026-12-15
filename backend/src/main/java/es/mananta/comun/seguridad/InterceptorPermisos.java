package es.mananta.comun.seguridad;

import java.lang.annotation.Annotation;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import es.mananta.comun.multientidad.ContextoEntidad;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Aplica {@link RequierePermiso} y cierra por defecto (S14): toda ruta de {@code /api/**} tiene que
 * declarar exactamente una de {@link #DECLARACIONES}; si no, {@code 403 sin_permiso} auditado. La prueba
 * de arquitectura ya impide compilar un controlador así: esto es la segunda barrera.
 *
 * <p>Aplica {@link RequierePermiso}. Los permisos salen siempre del {@link ContextoEntidad}, que abre el
 * filtro de acceso tras validar la membresía: nunca del navegador. La excepción la convierte en
 * {@code ProblemDetail} el manejador común de errores, que además audita el {@code 403}.
 */
public final class InterceptorPermisos implements HandlerInterceptor {

    /** Orden del interceptor: después del de módulos activos (un módulo apagado no existe). */
    public static final int ORDEN = 100;

    /** Las cuatro formas de declarar quién puede usar un endpoint. */
    public static final List<Class<? extends Annotation>> DECLARACIONES =
            List.of(RequierePermiso.class, SoloSuperAdmin.class, SoloSesion.class, SinSesion.class);

    private static final Logger LOG = LoggerFactory.getLogger(InterceptorPermisos.class);

    @Override
    public boolean preHandle(HttpServletRequest peticion, HttpServletResponse respuesta, Object manejador) {
        if (!(manejador instanceof HandlerMethod metodo)) {
            return true;
        }
        List<Class<? extends Annotation>> declaradas = declaraciones(metodo);
        if (declaradas.size() != 1) {
            LOG.warn("Endpoint sin una declaración de permiso válida: {}.{} {}",
                    metodo.getBeanType().getSimpleName(), metodo.getMethod().getName(), declaradas);
            throw new AccessDeniedException("Endpoint sin declaración de permiso");
        }
        if (declaradas.getFirst() != RequierePermiso.class) {
            // @SoloSuperAdmin lo aplica la seguridad de métodos; @SoloSesion y @SinSesion, la cadena de filtros.
            return true;
        }
        RequierePermiso requisito = requisito(metodo);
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

    /**
     * Declaraciones que rigen el método: las del propio método, o si no tiene ninguna, las de su clase
     * (en el método mandan sobre la clase).
     */
    public static List<Class<? extends Annotation>> declaraciones(HandlerMethod metodo) {
        List<Class<? extends Annotation>> enMetodo = DECLARACIONES.stream()
                .filter(tipo -> AnnotatedElementUtils.hasAnnotation(metodo.getMethod(), tipo))
                .toList();
        if (!enMetodo.isEmpty()) {
            return enMetodo;
        }
        return DECLARACIONES.stream()
                .filter(tipo -> AnnotatedElementUtils.hasAnnotation(metodo.getBeanType(), tipo))
                .toList();
    }

    private static RequierePermiso requisito(HandlerMethod metodo) {
        RequierePermiso enMetodo = AnnotatedElementUtils.findMergedAnnotation(metodo.getMethod(), RequierePermiso.class);
        return enMetodo != null
                ? enMetodo
                : AnnotatedElementUtils.findMergedAnnotation(metodo.getBeanType(), RequierePermiso.class);
    }
}

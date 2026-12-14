package es.mananta.entidad;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.HandlerInterceptor;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.api.ModuloOpcional;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Un módulo opcional desactivado no existe para la entidad: toda su API responde {@code 404
 * no_encontrado}, igual que una ruta inexistente (S10). Va antes de la comprobación de permisos, para
 * no revelar con un {@code 403} que el módulo existe.
 */
final class InterceptorModulos implements HandlerInterceptor {

    /** Antes que {@code InterceptorPermisos} (orden 100). */
    static final int ORDEN = 50;

    private static final Logger LOG = LoggerFactory.getLogger(InterceptorModulos.class);

    private final ModuloService modulos;

    InterceptorModulos(ModuloService modulos) {
        this.modulos = modulos;
    }

    @Override
    public boolean preHandle(HttpServletRequest peticion, HttpServletResponse respuesta, Object manejador) {
        ModuloOpcional modulo = ModuloOpcional.deRuta(peticion.getRequestURI()).orElse(null);
        if (modulo == null) {
            return true;
        }
        // Sin entidad activa no hay módulo que consultar: lo decide la comprobación de permisos (409).
        if (ContextoEntidad.entidadActiva().isPresent() && !modulos.estaActivo(modulo)) {
            LOG.debug("Petición a un módulo desactivado (modulo={})", modulo);
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        return true;
    }
}

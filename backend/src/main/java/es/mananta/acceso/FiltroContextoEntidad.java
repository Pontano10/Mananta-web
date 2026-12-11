package es.mananta.acceso;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.filter.OncePerRequestFilter;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.Problemas;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.SeguridadConfig;
import es.mananta.entidad.api.EntidadResumen;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import tools.jackson.databind.json.JsonMapper;

/**
 * Abre el {@link ContextoEntidad} de cada petición autenticada (S05, ADR-0003). La entidad activa sale
 * de la sesión del servidor y se vuelve a comprobar en la base de datos en cada petición:
 * <ul>
 *   <li>persona inexistente o bloqueada → se cierra la sesión y {@code 401};</li>
 *   <li>sin entidad activa y una sola entidad posible → se activa sola;</li>
 *   <li>membresía retirada → la sesión se queda sin entidad activa;</li>
 *   <li>entidad suspendida → {@code 403 entidad_suspendida}, salvo en {@code /api/yo} y
 *       {@code /api/salir}, para que la persona pueda elegir otra entidad o salir.</li>
 * </ul>
 */
final class FiltroContextoEntidad extends OncePerRequestFilter {

    /** Atributo de sesión con la entidad activa (texto del UUID). */
    static final String ATRIBUTO_ENTIDAD_ACTIVA = "mananta.entidadActiva";

    private static final Set<String> RUTAS_SIN_ENTIDAD =
            Set.of("/api/yo", YoController.RUTA_ENTIDAD_ACTIVA, LoginConfig.RUTA_SALIR);

    private static final Logger LOG = LoggerFactory.getLogger(FiltroContextoEntidad.class);
    private static final Logger LOG_SEGURIDAD = LoggerFactory.getLogger("es.mananta.seguridad");

    private final UsuarioService usuarios;
    private final MembresiaService membresias;
    private final JsonMapper json;

    FiltroContextoEntidad(UsuarioService usuarios, MembresiaService membresias, JsonMapper json) {
        this.usuarios = usuarios;
        this.membresias = membresias;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest peticion, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        Authentication autenticacion = SecurityContextHolder.getContext().getAuthentication();
        if (autenticacion == null || !(autenticacion.getPrincipal() instanceof OidcUser oidc)) {
            cadena.doFilter(peticion, respuesta);
            return;
        }
        Optional<Usuario> usuario = usuarios.buscarPorSub(oidc.getSubject()).filter(Usuario::activo);
        HttpSession sesion = peticion.getSession(false);
        if (usuario.isEmpty() || sesion == null) {
            // Persona que ya no existe o está bloqueada: se cierra su sesión.
            if (sesion != null) {
                sesion.invalidate();
            }
            SecurityContextHolder.clearContext();
            SeguridadConfig.escribir(respuesta, json, Problemas.de(CodigoError.NO_AUTENTICADO));
            return;
        }
        UUID usuarioId = usuario.get().getId();
        UUID entidadId = leerEntidadActiva(sesion);

        if (entidadId == null) {
            List<EntidadResumen> posibles = membresias.entidadesDe(usuarioId);
            if (posibles.size() == 1) {
                entidadId = posibles.getFirst().id();
                sesion.setAttribute(ATRIBUTO_ENTIDAD_ACTIVA, entidadId.toString());
                LOG.info("Entidad activa elegida automáticamente (usuario={}, entidad={})", usuarioId, entidadId);
            }
        } else {
            Optional<EntidadResumen> entidad = membresias.entidadConMembresia(usuarioId, entidadId);
            if (entidad.isEmpty()) {
                LOG_SEGURIDAD.info("Entidad activa sin membresía; se retira de la sesión (usuario={}, entidad={})",
                        usuarioId, entidadId);
                sesion.removeAttribute(ATRIBUTO_ENTIDAD_ACTIVA);
                entidadId = null;
            } else if (!entidad.get().estado().permiteEntrar()) {
                if (!RUTAS_SIN_ENTIDAD.contains(peticion.getRequestURI())) {
                    SeguridadConfig.escribir(respuesta, json, Problemas.de(CodigoError.ENTIDAD_SUSPENDIDA));
                    return;
                }
                entidadId = null;
            }
        }

        // Los permisos efectivos llegan con la matriz de S12.
        try (ContextoEntidad.Ambito ambito = ContextoEntidad.abrir(usuarioId, entidadId, Set.of())) {
            cadena.doFilter(peticion, respuesta);
        }
    }

    private static UUID leerEntidadActiva(HttpSession sesion) {
        if (!(sesion.getAttribute(ATRIBUTO_ENTIDAD_ACTIVA) instanceof String valor)) {
            return null;
        }
        try {
            return UUID.fromString(valor);
        } catch (IllegalArgumentException e) {
            sesion.removeAttribute(ATRIBUTO_ENTIDAD_ACTIVA);
            return null;
        }
    }
}

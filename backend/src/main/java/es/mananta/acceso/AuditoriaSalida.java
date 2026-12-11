package es.mananta.acceso;

import java.util.Map;
import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.logout.LogoutHandler;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.auditoria.ResultadoAuditoria;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Deja constancia de la salida ({@code POST /api/salir}) antes de que se invalide la sesión, cuando aún se
 * conoce la entidad activa. Si la petición no trae sesión autenticada no registra nada.
 */
class AuditoriaSalida implements LogoutHandler {

    private final UsuarioService usuarios;
    private final Auditor auditor;

    AuditoriaSalida(UsuarioService usuarios, Auditor auditor) {
        this.usuarios = usuarios;
        this.auditor = auditor;
    }

    @Override
    public void logout(HttpServletRequest peticion, HttpServletResponse respuesta, Authentication autenticacion) {
        if (autenticacion == null || !(autenticacion.getPrincipal() instanceof OidcUser oidc)) {
            return;
        }
        UUID usuario = usuarios.buscarPorSub(oidc.getSubject()).map(Usuario::getId).orElse(null);
        auditor.registrarPara(usuario, entidadActiva(peticion), "sesion.salir", "usuario", usuario,
                ResultadoAuditoria.EXITO, Map.of());
    }

    private static UUID entidadActiva(HttpServletRequest peticion) {
        HttpSession sesion = peticion.getSession(false);
        Object valor = sesion == null ? null : sesion.getAttribute(FiltroContextoEntidad.ATRIBUTO_ENTIDAD_ACTIVA);
        try {
            return valor == null ? null : UUID.fromString(valor.toString());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}

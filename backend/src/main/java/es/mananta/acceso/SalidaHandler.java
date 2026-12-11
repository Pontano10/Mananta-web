package es.mananta.acceso;

import java.io.IOException;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;
import org.springframework.web.util.UriComponentsBuilder;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.auditoria.EventoAuditoria;
import es.mananta.comun.auditoria.ResultadoAuditoria;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tras cerrar la sesión local ({@code POST /api/salir}) responde con la dirección a la que debe ir el
 * navegador para cerrar también la sesión en auth-server (RP-Initiated Logout). Es una respuesta JSON y
 * no una redirección porque la SPA llama con {@code fetch}, que no puede seguir una redirección a otro
 * origen.
 */
class SalidaHandler implements LogoutSuccessHandler {

    private final RegistroAuthServer registro;
    private final JsonMapper json;
    private final UsuarioService usuarios;
    private final Auditor auditor;

    SalidaHandler(RegistroAuthServer registro, JsonMapper json, UsuarioService usuarios, Auditor auditor) {
        this.registro = registro;
        this.json = json;
        this.usuarios = usuarios;
        this.auditor = auditor;
    }

    @Override
    public void onLogoutSuccess(HttpServletRequest peticion, HttpServletResponse respuesta, Authentication autenticacion)
            throws IOException {
        String inicio = UriComponentsBuilder.fromUriString(peticion.getRequestURL().toString())
                .replacePath("/").replaceQuery(null).build().toUriString();
        String destino = inicio;
        if (autenticacion != null && autenticacion.getPrincipal() instanceof OidcUser usuario) {
            auditor.registrarIndependiente(new EventoAuditoria(Auditor.LOGOUT, "sesion", null, ResultadoAuditoria.EXITO,
                    usuarios.buscarPorSub(usuario.getSubject()).map(Usuario::getId).orElse(null), null, null));
            Object finSesion = registro.registro().getProviderDetails()
                    .getConfigurationMetadata().get("end_session_endpoint");
            if (finSesion != null) {
                destino = UriComponentsBuilder.fromUriString(finSesion.toString())
                        .queryParam("id_token_hint", usuario.getIdToken().getTokenValue())
                        .queryParam("client_id", registro.registro().getClientId())
                        .queryParam("post_logout_redirect_uri", inicio)
                        .encode().build().toUriString();
            }
        }
        respuesta.setStatus(HttpServletResponse.SC_OK);
        respuesta.setContentType(MediaType.APPLICATION_JSON_VALUE);
        respuesta.setHeader("Cache-Control", "no-store");
        json.writeValue(respuesta.getOutputStream(), Map.of("url", destino));
    }
}

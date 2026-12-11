package es.mananta.acceso;

import java.io.IOException;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.auditoria.EventoAuditoria;
import es.mananta.comun.auditoria.ResultadoAuditoria;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Login fallido (respuesta de auth-server inválida, petición caducada…): se audita con el código de
 * error OAuth2 y se lleva al navegador a {@code /error}. El usuario bloqueado ya se audita, con su
 * identificador, en {@link UsuarioOidcService}.
 */
class FalloLoginHandler extends SimpleUrlAuthenticationFailureHandler {

    private static final Pattern CODIGO = Pattern.compile("[a-z_]{1,60}");

    private final Auditor auditor;

    FalloLoginHandler(Auditor auditor) {
        super("/error");
        this.auditor = auditor;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest peticion, HttpServletResponse respuesta,
            AuthenticationException error) throws IOException, ServletException {
        String motivo = error instanceof OAuth2AuthenticationException oauth
                && oauth.getError().getErrorCode() != null
                && CODIGO.matcher(oauth.getError().getErrorCode()).matches()
                ? oauth.getError().getErrorCode()
                : "desconocido";
        if (!UsuarioOidcService.ERROR_BLOQUEADO.equals(motivo)) {
            auditor.registrarIndependiente(new EventoAuditoria(Auditor.LOGIN, "sesion", null, ResultadoAuditoria.ERROR,
                    null, null, Map.of("motivo", motivo)));
        }
        super.onAuthenticationFailure(peticion, respuesta, error);
    }
}

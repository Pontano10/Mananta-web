package es.mananta.acceso;

import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.auditoria.ResultadoAuditoria;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.seguridad.SinSesion;

/**
 * Receptor de Back-Channel Logout de auth-server. Público (lo llama el servidor, no el navegador) y
 * sin CSRF; la autenticidad la da la firma del {@code logout_token}. Responde 200 si el token es válido
 * (aunque la sesión ya estuviera cerrada) y 400 en cualquier otro caso, sin dar detalles.
 */
@RestController
@SinSesion(motivo = "Lo llama auth-server; lo protege el logout_token firmado y de un solo uso")
class BackchannelLogoutController {

    private static final Logger LOG = LoggerFactory.getLogger(BackchannelLogoutController.class);

    private final ValidadorLogoutToken validador;
    private final CierreSesionesService cierres;
    private final UsuarioService usuarios;
    private final Auditor auditor;

    BackchannelLogoutController(ValidadorLogoutToken validador, CierreSesionesService cierres,
            UsuarioService usuarios, Auditor auditor) {
        this.validador = validador;
        this.cierres = cierres;
        this.usuarios = usuarios;
        this.auditor = auditor;
    }

    @PostMapping(path = LoginConfig.RUTA_BACKCHANNEL, consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    ResponseEntity<Void> cerrar(@RequestParam(name = "logout_token", required = false) String token) {
        if (token == null || token.isBlank()) {
            throw invalido("sin token");
        }
        Jwt jwt;
        try {
            jwt = validador.validar(token);
        } catch (JwtException e) {
            throw invalido(e.getMessage());
        }
        if (!cierres.anotarUso(jwt.getIssuer().toString(), jwt.getId(), jwt.getExpiresAt())) {
            throw invalido("jti repetido");
        }
        int cerradas = cierres.cerrar(jwt.getSubject(), jwt.getClaimAsString("sid"));
        LOG.info("Back-Channel Logout: {} sesiones cerradas", cerradas);
        UUID usuario = usuarios.buscarPorSub(jwt.getSubject()).map(Usuario::getId).orElse(null);
        auditor.registrarPara(usuario, null, "sesion.cierre_remoto", "usuario", usuario, ResultadoAuditoria.EXITO,
                Map.of("sesionesCerradas", cerradas));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).build();
    }

    private static ExcepcionNegocio invalido(String motivo) {
        // El motivo va al log (sin el token); la respuesta es siempre la misma.
        LOG.warn("Back-Channel Logout rechazado: {}", motivo);
        return new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
    }
}

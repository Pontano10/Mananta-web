package es.mananta.acceso;

import java.util.Map;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.auditoria.ResultadoAuditoria;

/**
 * Tras validar el ID token y leer UserInfo (lo hace {@link OidcUserService}), da de alta o actualiza
 * el {@link Usuario} y calcula los roles de Mananta. Un usuario bloqueado no entra.
 */
@Component
class UsuarioOidcService implements OAuth2UserService<OidcUserRequest, OidcUser> {

    /** Rol de Spring Security del SuperAdmin de Mananta. */
    static final String ROL_SUPERADMIN = "ROLE_SUPERADMIN";

    /** Cómo publica auth-server el rol {@code superadmin} de la aplicación {@code MANANTA} (claim {@code roles}). */
    static final String ROL_AUTH_SUPERADMIN = "ROLE_MANANTA_superadmin";

    private static final Logger LOG = LoggerFactory.getLogger(UsuarioOidcService.class);

    private final OidcUserService delegado = new OidcUserService();
    private final UsuarioService usuarios;
    private final Auditor auditor;

    UsuarioOidcService(UsuarioService usuarios, Auditor auditor) {
        this.usuarios = usuarios;
        this.auditor = auditor;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest peticion) {
        OidcUser oidc = delegado.loadUser(peticion);
        Usuario usuario = usuarios.registrarAcceso(oidc.getSubject(), oidc.getEmail(), nombre(oidc));
        if (!usuario.activo()) {
            LOG.info("Login rechazado: usuario bloqueado (usuario={})", usuario.getId());
            auditor.registrarPara(usuario.getId(), null, "sesion.entrar", "usuario", usuario.getId(),
                    ResultadoAuditoria.DENEGADO, Map.of("motivo", "usuario_bloqueado"));
            throw new OAuth2AuthenticationException(new OAuth2Error("usuario_bloqueado"));
        }
        LOG.info("Login correcto (usuario={})", usuario.getId());
        auditor.registrarPara(usuario.getId(), null, "sesion.entrar", "usuario", usuario.getId(),
                ResultadoAuditoria.EXITO, Map.of());
        return new DefaultOidcUser(autoridades(oidc), oidc.getIdToken(), oidc.getUserInfo(), "sub");
    }

    private static Collection<GrantedAuthority> autoridades(OidcUser oidc) {
        List<GrantedAuthority> autoridades = new ArrayList<>(oidc.getAuthorities());
        List<String> roles = oidc.getClaimAsStringList("roles");
        if (roles != null && roles.contains(ROL_AUTH_SUPERADMIN)) {
            autoridades.add(new SimpleGrantedAuthority(ROL_SUPERADMIN));
        }
        return autoridades;
    }

    private static String nombre(OidcUser oidc) {
        if (oidc.getFullName() != null && !oidc.getFullName().isBlank()) {
            return oidc.getFullName();
        }
        return oidc.getPreferredUsername();
    }
}

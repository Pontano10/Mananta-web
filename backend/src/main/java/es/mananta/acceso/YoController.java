package es.mananta.acceso;

import java.util.List;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/** Quién soy: los datos que la SPA necesita para pintar la sesión. Nunca incluye tokens. */
@RestController
@RequestMapping("/api/yo")
class YoController {

    private final UsuarioService usuarios;

    YoController(UsuarioService usuarios) {
        this.usuarios = usuarios;
    }

    @GetMapping
    ResponseEntity<Yo> yo(@AuthenticationPrincipal OidcUser oidc, HttpServletRequest peticion) {
        Usuario usuario = oidc == null ? null : usuarios.buscarPorSub(oidc.getSubject())
                .filter(Usuario::activo)
                .orElse(null);
        if (usuario == null) {
            // Sesión de una persona que ya no existe o está bloqueada: se cierra.
            HttpSession sesion = peticion.getSession(false);
            if (sesion != null) {
                sesion.invalidate();
            }
            throw new ExcepcionNegocio(CodigoError.NO_AUTENTICADO);
        }
        boolean superAdmin = oidc.getAuthorities().stream()
                .anyMatch(a -> UsuarioOidcService.ROL_SUPERADMIN.equals(a.getAuthority()));
        Yo yo = new Yo(
                new UsuarioResumen(usuario.getId(), usuario.getNombre(), usuario.getEmail()),
                superAdmin,
                null,
                List.of());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(yo);
    }

    /**
     * Respuesta de {@code GET /api/yo} ({@code frontend/src/app/core/sesion/yo.ts}). La entidad activa y
     * los permisos llegan con S05.
     */
    record Yo(UsuarioResumen usuario, boolean superAdmin, Object entidadActiva, List<String> permisos) {
    }

    record UsuarioResumen(UUID id, String nombre, String correo) {
    }
}

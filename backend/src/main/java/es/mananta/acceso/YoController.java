package es.mananta.acceso;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.auditoria.EventoAuditoria;
import es.mananta.comun.auditoria.ResultadoAuditoria;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.api.EntidadResumen;
import es.mananta.entidad.api.TipoEntidad;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/** Quién soy y con qué entidad trabajo: los datos que la SPA necesita para pintar la sesión. Nunca tokens. */
@RestController
@RequestMapping(YoController.RUTA)
class YoController {

    static final String RUTA = "/api/yo";
    static final String RUTA_ENTIDAD_ACTIVA = RUTA + "/entidad-activa";

    private static final Logger LOG = LoggerFactory.getLogger(YoController.class);

    private final UsuarioService usuarios;
    private final MembresiaService membresias;
    private final Auditor auditor;

    YoController(UsuarioService usuarios, MembresiaService membresias, Auditor auditor) {
        this.usuarios = usuarios;
        this.membresias = membresias;
        this.auditor = auditor;
    }

    @GetMapping
    ResponseEntity<Yo> yo(@AuthenticationPrincipal OidcUser oidc) {
        return respuesta(yo(oidc, ContextoEntidad.entidadActiva().orElse(null)));
    }

    /**
     * Cambia la entidad activa de la sesión. Si la persona no tiene membresía activa en ella, {@code 404}
     * (igual que si no existiera); si está suspendida, {@code 403 entidad_suspendida}. Rota el
     * identificador de sesión.
     */
    @PutMapping("/entidad-activa")
    ResponseEntity<Yo> cambiarEntidad(
            @AuthenticationPrincipal OidcUser oidc,
            @Valid @RequestBody CambioEntidad cambio,
            HttpServletRequest peticion) {
        UUID usuarioId = usuario().getId();
        EntidadResumen entidad = membresias.entidadConMembresia(usuarioId, cambio.entidadId()).orElse(null);
        if (entidad == null) {
            // Entidad inexistente o ajena: igual que si no existiera, pero queda el intento.
            auditor.registrarDenegado(Auditor.CAMBIO_ENTIDAD, "entidad", cambio.entidadId(),
                    Map.of("motivo", "sin_membresia"));
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        if (!entidad.estado().permiteEntrar()) {
            auditor.registrarDenegado(Auditor.CAMBIO_ENTIDAD, "entidad", entidad.id(),
                    Map.of("motivo", CodigoError.ENTIDAD_SUSPENDIDA.codigo()));
            throw new ExcepcionNegocio(CodigoError.ENTIDAD_SUSPENDIDA);
        }
        UUID anterior = ContextoEntidad.entidadActiva().orElse(null);
        peticion.changeSessionId();
        peticion.getSession().setAttribute(FiltroContextoEntidad.ATRIBUTO_ENTIDAD_ACTIVA, entidad.id().toString());
        LOG.info("Cambio de entidad activa (usuario={}, entidad={})", usuarioId, entidad.id());
        auditor.registrarIndependiente(new EventoAuditoria(Auditor.CAMBIO_ENTIDAD, "entidad", entidad.id(),
                ResultadoAuditoria.EXITO, usuarioId, entidad.id(),
                anterior == null ? null : Map.of("anterior", anterior)));
        return respuesta(yo(oidc, entidad.id()));
    }

    private Yo yo(OidcUser oidc, UUID entidadActivaId) {
        Usuario usuario = usuario();
        List<EntidadResumen> entidades = membresias.entidadesDe(usuario.getId());
        EntidadYo activa = entidades.stream()
                .filter(entidad -> entidad.id().equals(entidadActivaId))
                .findFirst()
                .map(EntidadYo::de)
                .orElse(null);
        boolean superAdmin = oidc.getAuthorities().stream()
                .anyMatch(a -> UsuarioOidcService.ROL_SUPERADMIN.equals(a.getAuthority()));
        return new Yo(
                new UsuarioResumen(usuario.getId(), usuario.getNombre(), usuario.getEmail()),
                superAdmin,
                activa,
                entidades.stream().map(EntidadYo::de).toList(),
                List.copyOf(ContextoEntidad.permisos()));
    }

    /** El filtro de contexto ya ha comprobado que la persona existe y está activa. */
    private Usuario usuario() {
        return ContextoEntidad.usuario()
                .flatMap(usuarios::buscar)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
    }

    private static ResponseEntity<Yo> respuesta(Yo yo) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(yo);
    }

    record CambioEntidad(@NotNull UUID entidadId) {
    }

    /** Respuesta de {@code GET /api/yo} ({@code frontend/src/app/core/sesion/yo.ts}). */
    record Yo(
            UsuarioResumen usuario,
            boolean superAdmin,
            EntidadYo entidadActiva,
            List<EntidadYo> entidades,
            List<String> permisos) {
    }

    record UsuarioResumen(UUID id, String nombre, String correo) {
    }

    record EntidadYo(UUID id, String nombre, TipoEntidad tipo) {
        static EntidadYo de(EntidadResumen entidad) {
            return new EntidadYo(entidad.id(), entidad.nombre(), entidad.tipo());
        }
    }
}

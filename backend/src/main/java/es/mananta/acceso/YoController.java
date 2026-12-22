package es.mananta.acceso;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.auditoria.ResultadoAuditoria;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.AparienciaEntidad;
import es.mananta.entidad.api.EntidadResumen;
import es.mananta.entidad.api.EstadoEntidad;
import es.mananta.entidad.api.ModuloOpcional;
import es.mananta.entidad.api.TipoEntidad;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import es.mananta.comun.seguridad.SoloSesion;

/** Quién soy y con qué entidad trabajo: los datos que la SPA necesita para pintar la sesión. Nunca tokens. */
@RestController
@SoloSesion(motivo = "Datos de la propia sesión: quién soy, mis entidades y mis permisos")
@RequestMapping(YoController.RUTA)
class YoController {

    static final String RUTA = "/api/yo";
    static final String RUTA_ENTIDAD_ACTIVA = RUTA + "/entidad-activa";

    private static final Logger LOG = LoggerFactory.getLogger(YoController.class);

    private final UsuarioService usuarios;
    private final MembresiaService membresias;
    private final EntidadService entidadesService;
    private final Auditor auditor;

    YoController(UsuarioService usuarios, MembresiaService membresias, EntidadService entidadesService,
            Auditor auditor) {
        this.usuarios = usuarios;
        this.membresias = membresias;
        this.entidadesService = entidadesService;
        this.auditor = auditor;
    }

    @GetMapping
    ResponseEntity<Yo> yo(@AuthenticationPrincipal OidcUser oidc) {
        return respuesta(yo(oidc, ContextoEntidad.entidadActiva().orElse(null), ContextoEntidad.permisos()));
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
        EntidadResumen entidad = membresias.entidadConMembresia(usuarioId, cambio.entidadId())
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        if (!entidad.estado().permiteEntrar()) {
            throw new ExcepcionNegocio(CodigoError.ENTIDAD_SUSPENDIDA);
        }
        UUID anterior = ContextoEntidad.entidadActiva().orElse(null);
        peticion.changeSessionId();
        peticion.getSession().setAttribute(FiltroContextoEntidad.ATRIBUTO_ENTIDAD_ACTIVA, entidad.id().toString());
        LOG.info("Cambio de entidad activa (usuario={}, entidad={})", usuarioId, entidad.id());
        Map<String, Object> detalle = new HashMap<>();
        detalle.put("entidadAnterior", anterior);
        auditor.registrarPara(usuarioId, entidad.id(), "entidad.cambiar", "entidad", entidad.id(),
                ResultadoAuditoria.EXITO, detalle);
        Set<String> permisos = membresias.permisosEfectivos(usuarioId, entidad.id());
        return respuesta(ContextoEntidad.ejecutarPara(entidad.id(), () -> yo(oidc, entidad.id(), permisos)));
    }

    /** Con {@code entidadActivaId}, el contexto en curso tiene que ser el de esa entidad. */
    private Yo yo(OidcUser oidc, UUID entidadActivaId, Set<String> permisos) {
        Usuario usuario = usuario();
        List<EntidadResumen> entidades = membresias.entidadesDe(usuario.getId());
        boolean pertenece = entidadActivaId != null
                && entidades.stream().anyMatch(entidad -> entidad.id().equals(entidadActivaId));
        AparienciaEntidad apariencia = pertenece ? entidadesService.apariencia().orElse(null) : null;
        EntidadYo activa = entidades.stream()
                .filter(entidad -> entidad.id().equals(entidadActivaId))
                .findFirst()
                .map(entidad -> EntidadYo.de(entidad, apariencia))
                .orElse(null);
        List<ModuloOpcional> modulos = apariencia == null ? List.of() : apariencia.modulos();
        boolean superAdmin = oidc.getAuthorities().stream()
                .anyMatch(a -> UsuarioOidcService.ROL_SUPERADMIN.equals(a.getAuthority()));
        return new Yo(
                new UsuarioResumen(usuario.getId(), usuario.getNombre(), usuario.getEmail()),
                superAdmin,
                activa,
                entidades.stream().map(entidad -> EntidadYo.de(entidad, null)).toList(),
                permisos.stream().sorted().toList(),
                modulos);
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
            List<String> permisos,
            List<ModuloOpcional> modulos) {
    }

    record UsuarioResumen(UUID id, String nombre, String correo) {
    }

    /**
     * Entidad; los colores, el logotipo y el nombre propio de la sede solo vienen en la activa. Con el tipo
     * y el nombre de la sede, la SPA resuelve la terminología (S11) desde sus ficheros de traducción.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record EntidadYo(UUID id, String nombre, TipoEntidad tipo, String colorPrimario, String colorSecundario,
            String logoUrl, String nombreSede, EstadoEntidad estado) {
        /** El estado solo va en la activa: la SPA avisa en todas las pantallas si está en solo lectura (E9). */
        static EntidadYo de(EntidadResumen entidad, AparienciaEntidad apariencia) {
            return apariencia == null
                    ? new EntidadYo(entidad.id(), entidad.nombre(), entidad.tipo(), null, null, null, null, null)
                    : new EntidadYo(entidad.id(), entidad.nombre(), entidad.tipo(), apariencia.colorPrimario(),
                            apariencia.colorSecundario(), apariencia.logoUrl(), apariencia.nombreSede(),
                            entidad.estado());
        }
    }
}

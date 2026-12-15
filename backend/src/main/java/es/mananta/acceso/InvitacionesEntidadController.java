package es.mananta.acceso;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.acceso.api.InvitacionResumen;
import es.mananta.acceso.api.NuevaInvitacion;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Invitaciones de la entidad activa (S13), con la mecánica de S09: outbox hacia auth-server, 7 días de
 * validez y límite por hora. Las respuestas reflejan el envío inmediato, que ocurre al confirmar.
 */
@RestController
@RequestMapping("/api/entidad/invitaciones")
@Tag(name = "Entidad: invitaciones", description = "Invitaciones a la entidad activa")
class InvitacionesEntidadController {

    private final UsuariosEntidadService usuarios;
    private final InvitacionService invitaciones;

    InvitacionesEntidadController(UsuariosEntidadService usuarios, InvitacionService invitaciones) {
        this.usuarios = usuarios;
        this.invitaciones = invitaciones;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver las invitaciones", description = "De la más reciente a la más antigua.")
    public List<InvitacionResumen> listar() {
        return invitaciones.invitaciones();
    }

    @GetMapping("/{id}")
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver una invitación", description = "404 si no es de la entidad activa.")
    public InvitacionResumen ver(@PathVariable UUID id) {
        return invitaciones.invitacion(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Invitar a una persona",
            description = "Con uno o varios perfiles. 409 invitacion_duplicada o ya_tiene_acceso; 403 solo_administrador "
                    + "si invita como Administrador sin serlo; 422 si un perfil no existe; 429 demasiadas_peticiones.")
    public InvitacionResumen invitar(@Valid @RequestBody NuevaInvitacion nueva) {
        return invitaciones.invitacion(usuarios.invitar(nueva).id());
    }

    @PostMapping("/{id}/reenviar")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Reenviar una invitación", description = "Anula la anterior y envía otra con un plazo nuevo.")
    public InvitacionResumen reenviar(@PathVariable UUID id) {
        return invitaciones.invitacion(usuarios.reenviar(id).id());
    }

    @DeleteMapping("/{id}")
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Anular una invitación", description = "El enlace del correo deja de servir.")
    public InvitacionResumen anular(@PathVariable UUID id) {
        return invitaciones.invitacion(invitaciones.anular(id).id());
    }
}

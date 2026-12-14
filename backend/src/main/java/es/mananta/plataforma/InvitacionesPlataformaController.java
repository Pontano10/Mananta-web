package es.mananta.plataforma;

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
import es.mananta.comun.seguridad.SoloSuperAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Invitaciones del Administrador de cada entidad por el SuperAdmin (S09). La gestión de usuarios por el
 * propio Administrador llega en S13.
 */
@RestController
@RequestMapping("/api/plataforma/entidades/{entidad}/invitaciones")
@SoloSuperAdmin
@Tag(name = "Plataforma: invitaciones", description = "Solo SuperAdmin")
class InvitacionesPlataformaController {

    private final InvitacionesEntidad invitaciones;

    InvitacionesPlataformaController(InvitacionesEntidad invitaciones) {
        this.invitaciones = invitaciones;
    }

    @GetMapping
    @Operation(summary = "Invitaciones de una entidad", description = "De la más reciente a la más antigua.")
    public List<InvitacionResumen> listar(@PathVariable UUID entidad) {
        return invitaciones.listar(entidad);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Invitar al Administrador",
            description = "auth-server envía el correo; al entrar con ese correo verificado, la persona queda como "
                    + "Administrador de la entidad. 409 invitacion_duplicada si ya hay una pendiente para ese correo; "
                    + "429 demasiadas_peticiones si se supera el límite por hora.")
    public InvitacionResumen invitar(@PathVariable UUID entidad, @Valid @RequestBody InvitacionAdministrador datos) {
        return invitaciones.invitarAdministrador(entidad, datos);
    }

    @PostMapping("/{id}/reenviar")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Reenviar una invitación", description = "Anula la anterior y envía otra con un plazo nuevo.")
    public InvitacionResumen reenviar(@PathVariable UUID entidad, @PathVariable UUID id) {
        return invitaciones.reenviar(entidad, id);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Anular una invitación", description = "El enlace del correo deja de servir.")
    public InvitacionResumen anular(@PathVariable UUID entidad, @PathVariable UUID id) {
        return invitaciones.anular(entidad, id);
    }
}

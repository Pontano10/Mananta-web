package es.mananta.acceso;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.acceso.api.PaginaUsuarios;
import es.mananta.acceso.api.UsuarioEntidad;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Usuarios de la entidad activa (S13): perfiles, bloqueo y retirada del acceso. */
@RestController
@RequestMapping("/api/entidad/usuarios")
@Tag(name = "Entidad: usuarios", description = "Personas con acceso a la entidad activa")
class UsuariosEntidadController {

    private final UsuariosEntidadService usuarios;

    UsuariosEntidadController(UsuariosEntidadService usuarios) {
        this.usuarios = usuarios;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver los usuarios",
            description = "Personas activas y bloqueadas, por nombre, de 50 en 50. «buscar» filtra por nombre o correo; «sinFicha», solo quien no tiene ficha de hermano.")
    public PaginaUsuarios listar(@RequestParam(required = false) @Size(max = 100) String buscar,
            @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "false") boolean sinFicha) {
        return usuarios.listar(buscar, pagina, sinFicha);
    }

    @GetMapping("/{id}")
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver un usuario", description = "404 si no es de la entidad activa.")
    public UsuarioEntidad ver(@PathVariable UUID id) {
        return usuarios.usuario(id);
    }

    @PutMapping("/{id}/perfiles")
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar los perfiles",
            description = "Sustituye la lista completa (al menos uno). Se aplica en la siguiente petición de la persona. "
                    + "403 solo_administrador si da o quita el perfil de Administrador sin serlo; 409 "
                    + "accion_sobre_si_mismo si alguien se lo quita a sí mismo; 409 ultimo_administrador.")
    public UsuarioEntidad cambiarPerfiles(@PathVariable UUID id, @Valid @RequestBody Perfiles cuerpo) {
        return usuarios.cambiarPerfiles(id, cuerpo.perfiles());
    }

    @PostMapping("/{id}/bloquear")
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Bloquear en la entidad",
            description = "No podrá entrar en esta entidad desde su siguiente petición; conserva sus perfiles.")
    public UsuarioEntidad bloquear(@PathVariable UUID id, @Valid @RequestBody(required = false) Motivo cuerpo) {
        return usuarios.bloquear(id, cuerpo == null ? null : cuerpo.motivo());
    }

    @PostMapping("/{id}/desbloquear")
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Desbloquear", description = "Vuelve a entrar con los perfiles que tenía.")
    public UsuarioEntidad desbloquear(@PathVariable UUID id) {
        return usuarios.desbloquear(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Retirar el acceso",
            description = "La membresía queda de baja como historial; para volver hay que invitarla de nuevo.")
    public void retirar(@PathVariable UUID id) {
        usuarios.retirar(id);
    }

    record Perfiles(
            @NotEmpty @Size(max = 20) List<@NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{0,39}$") String> perfiles) {
    }

    record Motivo(@Size(max = 500) @Pattern(regexp = "[^\\p{Cntrl}]*") String motivo) {
    }
}

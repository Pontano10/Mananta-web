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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.acceso.api.PerfilResumen;
import es.mananta.acceso.api.TipoPerfil;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Perfiles personalizados de la entidad activa (S12): los crea el Administrador para lo que no cubren los
 * perfiles base ni los cargos. Empiezan sin permisos; se los da la matriz.
 */
@RestController
@RequestMapping("/api/entidad/perfiles-personalizados")
@Tag(name = "Entidad: perfiles personalizados", description = "Perfiles propios de la entidad activa")
class PerfilesPersonalizadosController {

    private final PerfilService perfiles;

    PerfilesPersonalizadosController(PerfilService perfiles) {
        this.perfiles = perfiles;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver los perfiles personalizados", description = "En el orden en que se muestran.")
    public List<PerfilResumen> listar() {
        return perfiles.listar(TipoPerfil.PERSONALIZADO);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Crear un perfil personalizado",
            description = "Se añade al final, sin permisos. 409 nombre_repetido si ya hay un perfil que se llama igual.")
    public PerfilResumen crear(@Valid @RequestBody Nombre cuerpo) {
        return perfiles.crear(TipoPerfil.PERSONALIZADO, cuerpo.nombre());
    }

    @PutMapping("/{id}")
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar el nombre de un perfil personalizado",
            description = "409 nombre_repetido si ya hay un perfil que se llama igual.")
    public PerfilResumen renombrar(@PathVariable UUID id, @Valid @RequestBody Nombre cuerpo) {
        return perfiles.renombrar(TipoPerfil.PERSONALIZADO, id, cuerpo.nombre());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar un perfil personalizado",
            description = "También su fila de la matriz. 409 en_uso si alguien lo tiene o está en una invitación.")
    public void borrar(@PathVariable UUID id) {
        perfiles.borrar(TipoPerfil.PERSONALIZADO, id);
    }

    @PutMapping("/orden")
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar el orden", description = "Con todos los perfiles personalizados, cada uno una vez.")
    public List<PerfilResumen> ordenar(@Valid @RequestBody Orden orden) {
        return perfiles.ordenar(TipoPerfil.PERSONALIZADO, orden.ids());
    }

    record Nombre(@NotNull @Size(max = 100) String nombre) {
    }

    record Orden(@NotEmpty @Size(max = 200) List<@NotNull UUID> ids) {
    }
}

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
 * Cargos de la entidad activa (S11): los predefinidos de su tipo y los que añada. Los perfiles base no
 * se tocan aquí, y los permisos de cada cargo se ponen en la matriz (S12).
 */
@RestController
@RequestMapping("/api/entidad/cargos")
@Tag(name = "Entidad: cargos", description = "Cargos de la entidad activa")
class CargosController {

    private final PerfilService perfiles;

    CargosController(PerfilService perfiles) {
        this.perfiles = perfiles;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver los cargos", description = "En el orden en que se muestran.")
    public List<PerfilResumen> listar() {
        return perfiles.listar(TipoPerfil.CARGO);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Añadir un cargo",
            description = "Se añade al final. 409 nombre_repetido si ya hay un perfil que se llama igual.")
    public PerfilResumen crear(@Valid @RequestBody Nombre cuerpo) {
        return perfiles.crear(TipoPerfil.CARGO, cuerpo.nombre());
    }

    @PutMapping("/{id}")
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar el nombre de un cargo",
            description = "409 nombre_repetido si ya hay un perfil que se llama igual.")
    public PerfilResumen renombrar(@PathVariable UUID id, @Valid @RequestBody Nombre cuerpo) {
        return perfiles.renombrar(TipoPerfil.CARGO, id, cuerpo.nombre());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar un cargo", description = "409 en_uso si alguien lo tiene o está en una invitación.")
    public void borrar(@PathVariable UUID id) {
        perfiles.borrar(TipoPerfil.CARGO, id);
    }

    @PutMapping("/orden")
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar el orden", description = "Con todos los cargos de la entidad, cada uno una vez.")
    public List<PerfilResumen> ordenar(@Valid @RequestBody Orden orden) {
        return perfiles.ordenar(TipoPerfil.CARGO, orden.ids());
    }

    record Nombre(@NotNull @Size(max = 100) String nombre) {
    }

    record Orden(@NotEmpty @Size(max = 200) List<@NotNull UUID> ids) {
    }
}

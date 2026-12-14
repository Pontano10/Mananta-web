package es.mananta.calendario;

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

import es.mananta.calendario.api.TipoActoResumen;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Actos propios de la entidad activa (S11). Se editan desde la configuración de la entidad. */
@RestController
@RequestMapping("/api/entidad/actos")
@Tag(name = "Entidad: actos", description = "Actos propios de la entidad activa")
class TiposActoController {

    private final TiposActoService actos;

    TiposActoController(TiposActoService actos) {
        this.actos = actos;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver los actos", description = "En el orden en que se muestran.")
    public List<TipoActoResumen> listar() {
        return actos.listar();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Añadir un acto", description = "Se añade al final. 409 nombre_repetido si ya hay uno igual.")
    public TipoActoResumen crear(@Valid @RequestBody Nombre cuerpo) {
        return actos.crear(cuerpo.nombre());
    }

    @PutMapping("/{id}")
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar el nombre de un acto", description = "409 nombre_repetido si ya hay uno igual.")
    public TipoActoResumen renombrar(@PathVariable UUID id, @Valid @RequestBody Nombre cuerpo) {
        return actos.renombrar(id, cuerpo.nombre());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar un acto")
    public void borrar(@PathVariable UUID id) {
        actos.borrar(id);
    }

    @PutMapping("/orden")
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar el orden", description = "Con todos los actos de la entidad, cada uno una vez.")
    public List<TipoActoResumen> ordenar(@Valid @RequestBody Orden orden) {
        return actos.ordenar(orden.ids());
    }

    record Nombre(@NotNull @Size(max = 100) String nombre) {
    }

    record Orden(@NotEmpty @Size(max = 200) List<@NotNull UUID> ids) {
    }
}

package es.mananta.censo;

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

import es.mananta.censo.api.CategoriaCuotaResumen;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Categorías de cuota de la entidad activa (S17). Son datos del censo: se editan con CENSO:EDITAR. */
@RestController
@RequestMapping("/api/censo/categorias")
@Tag(name = "Censo: categorías de cuota", description = "Categorías de cuota de la entidad activa")
class CategoriasCuotaController {

    private final CategoriasCuotaService categorias;

    CategoriasCuotaController(CategoriasCuotaService categorias) {
        this.categorias = categorias;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver las categorías", description = "En el orden en que se muestran, con cuántos hermanos tiene cada una.")
    public List<CategoriaCuotaResumen> listar() {
        return categorias.listar();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Añadir una categoría", description = "Activa y al final. 409 nombre_repetido.")
    public CategoriaCuotaResumen crear(@Valid @RequestBody Nombre cuerpo) {
        return categorias.crear(cuerpo.nombre());
    }

    @PutMapping("/{id}")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar el nombre", description = "409 nombre_repetido.")
    public CategoriaCuotaResumen renombrar(@PathVariable UUID id, @Valid @RequestBody Nombre cuerpo) {
        return categorias.renombrar(id, cuerpo.nombre());
    }

    @PutMapping("/{id}/activa")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Activar o desactivar",
            description = "Una desactivada no se asigna a fichas; las que la tienen la conservan. La de por defecto no se desactiva (422).")
    public CategoriaCuotaResumen activar(@PathVariable UUID id, @Valid @RequestBody Activa cuerpo) {
        return categorias.activar(id, cuerpo.activa());
    }

    @PutMapping("/{id}/por-defecto")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Marcar por defecto", description = "La que se propone en las altas. Tiene que estar activa (422).")
    public List<CategoriaCuotaResumen> marcarPorDefecto(@PathVariable UUID id) {
        return categorias.marcarPorDefecto(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar una categoría", description = "Solo sin hermanos (409 en_uso) y si no es la de por defecto (422).")
    public void borrar(@PathVariable UUID id) {
        categorias.borrar(id);
    }

    @PutMapping("/orden")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar el orden", description = "Con todas las categorías de la entidad, cada una una vez.")
    public List<CategoriaCuotaResumen> ordenar(@Valid @RequestBody Orden orden) {
        return categorias.ordenar(orden.ids());
    }

    record Nombre(@NotNull @Size(max = 100) String nombre) {
    }

    record Activa(@NotNull Boolean activa) {
    }

    record Orden(@NotEmpty @Size(max = 200) List<@NotNull UUID> ids) {
    }
}

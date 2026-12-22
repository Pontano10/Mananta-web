package es.mananta.donativos;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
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

import es.mananta.censo.api.HermanoReferencia;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.donativos.api.DatosDonante;
import es.mananta.donativos.api.DonanteVista;
import es.mananta.donativos.api.PaginaDonantes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

/** Donantes de la entidad activa (S41). Con el módulo Donativos apagado, todo da 404. */
@RestController
@RequestMapping("/api/donativos")
@Validated
@Tag(name = "Donativos: donantes", description = "Hermanos o terceros que donan, con NIF")
class DonantesController {

    private final DonantesService donantes;

    DonantesController(DonantesService donantes) {
        this.donantes = donantes;
    }

    @GetMapping("/donantes")
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Donantes", description = "50 por página, por nombre. Busca por nombre o NIF exacto. NIF enmascarado.")
    public PaginaDonantes listar(@RequestParam(required = false) @Size(max = 100) String texto,
            @RequestParam(defaultValue = "false") boolean archivados, @RequestParam(defaultValue = "0") int pagina) {
        return donantes.listar(texto, archivados, pagina);
    }

    @GetMapping("/donantes/{id}")
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Un donante", description = "Con EDITAR, NIF y domicilio completos; con VER, NIF enmascarado y sin domicilio.")
    public DonanteVista detalle(@PathVariable UUID id) {
        return donantes.detalle(id);
    }

    @PostMapping("/donantes")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Dar de alta un donante", description = "409 nif_repetido.")
    public DonanteVista crear(@Valid @RequestBody DatosDonante datos) {
        return donantes.crear(datos);
    }

    @PostMapping("/donantes/desde-hermano/{hermanoId}")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Dar de alta como donante a un hermano",
            description = "Exige además CENSO:VER. Copia nombre, DNI y domicilio de su ficha. 409 ya_es_donante o nif_repetido; 422 sin_dni.")
    public DonanteVista desdeHermano(@PathVariable UUID hermanoId) {
        return donantes.crearDesdeHermano(hermanoId);
    }

    @PutMapping("/donantes/{id}")
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar un donante", description = "Con su versión. 409 conflicto o nif_repetido.")
    public DonanteVista modificar(@PathVariable UUID id, @Valid @RequestBody DatosDonante datos) {
        return donantes.modificar(id, datos);
    }

    @PostMapping("/donantes/{id}/archivar")
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Archivar un donante", description = "Deja de ofrecerse al registrar donativos.")
    public DonanteVista archivar(@PathVariable UUID id) {
        return donantes.archivar(id, true);
    }

    @PostMapping("/donantes/{id}/recuperar")
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Recuperar un donante archivado")
    public DonanteVista recuperar(@PathVariable UUID id) {
        return donantes.archivar(id, false);
    }

    @DeleteMapping("/donantes/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar un donante sin donativos", description = "409 en_uso si tiene alguno.")
    public void borrar(@PathVariable UUID id) {
        donantes.borrar(id);
    }

    @GetMapping("/hermanos")
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Buscar hermanos activos para darlos de alta como donantes",
            description = "Exige además CENSO:VER. Por número o parte del nombre; como mucho 20, solo número y nombre.")
    public List<HermanoReferencia> buscarHermanos(@RequestParam(defaultValue = "") @Size(max = 100) String buscar) {
        return donantes.buscarHermanos(buscar);
    }
}

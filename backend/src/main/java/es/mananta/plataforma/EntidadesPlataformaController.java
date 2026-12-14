package es.mananta.plataforma;

import java.util.UUID;

import org.springframework.core.io.InputStreamResource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import es.mananta.comun.ficheros.DescargaFichero;
import es.mananta.comun.seguridad.SoloSuperAdmin;
import es.mananta.entidad.api.EntidadListada;
import es.mananta.entidad.api.EstadoEntidad;
import es.mananta.entidad.api.FiltroEntidades;
import es.mananta.entidad.api.TipoEntidad;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/** API de plataforma para el SuperAdmin: alta, edición, estado y logotipo de las entidades (S08). */
@RestController
@RequestMapping("/api/plataforma/entidades")
@SoloSuperAdmin
@Tag(name = "Plataforma: entidades", description = "Solo SuperAdmin")
class EntidadesPlataformaController {

    private final GestionEntidades gestion;

    EntidadesPlataformaController(GestionEntidades gestion) {
        this.gestion = gestion;
    }

    @GetMapping
    @Operation(summary = "Listar entidades", description = "Paginado; busca en nombre, localidad y CIF.")
    public Pagina<EntidadListada> listar(
            @RequestParam(required = false) @Size(max = 100) String texto,
            @RequestParam(required = false) TipoEntidad tipo,
            @RequestParam(required = false) EstadoEntidad estado,
            @RequestParam(defaultValue = "0") @Min(0) int pagina,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int tamano) {
        PageRequest peticion = PageRequest.of(pagina, tamano, Sort.by("nombre").ascending().and(Sort.by("id")));
        return Pagina.de(gestion.listar(new FiltroEntidades(texto, tipo, estado), peticion));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Ver una entidad")
    public FichaEntidad ver(@PathVariable UUID id) {
        return gestion.ficha(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Dar de alta una entidad", description = "Crea sus perfiles base y cargos del tipo.")
    public FichaEntidad crear(@Valid @RequestBody AltaEntidad alta) {
        return gestion.crear(alta);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Modificar los datos de una entidad")
    public FichaEntidad modificar(@PathVariable UUID id, @Valid @RequestBody FormularioEntidad datos) {
        return gestion.modificar(id, datos);
    }

    @PostMapping("/{id}/estado")
    @Operation(summary = "Cambiar el estado de una entidad", description = "El motivo es obligatorio.")
    public FichaEntidad cambiarEstado(@PathVariable UUID id, @Valid @RequestBody CambioEstado cambio) {
        return gestion.cambiarEstado(id, cambio);
    }

    @PutMapping(path = "/{id}/logotipo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Subir el logotipo", description = "PNG, JPEG o WebP de 1 MB como mucho.")
    public FichaEntidad subirLogotipo(@PathVariable UUID id, @RequestPart("fichero") MultipartFile fichero) {
        return gestion.subirLogotipo(id, fichero);
    }

    @GetMapping("/{id}/logotipo")
    @Operation(summary = "Ver el logotipo")
    public ResponseEntity<InputStreamResource> logotipo(@PathVariable UUID id) {
        return DescargaFichero.comoAdjunto(gestion.logotipo(id));
    }
}

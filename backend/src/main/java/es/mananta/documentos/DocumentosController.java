package es.mananta.documentos;

import java.util.List;
import java.util.UUID;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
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

import es.mananta.acceso.PerfilService;
import es.mananta.acceso.api.PerfilResumen;
import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.api.HermanoReferencia;
import es.mananta.comun.ficheros.DescargaFichero;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.documentos.api.AlcanceDocumento;
import es.mananta.documentos.api.AlcancePedido;
import es.mananta.documentos.api.CarpetaVista;
import es.mananta.documentos.api.DatosCarpeta;
import es.mananta.documentos.api.DatosDocumento;
import es.mananta.documentos.api.DocumentoDetalle;
import es.mananta.documentos.api.PaginaDocumentos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

/** Biblioteca de documentos (S23). Leer y descargar exige {@code DOCUMENTOS:VER}; cambiar, {@code EDITAR}. */
@RestController
@RequestMapping("/api/documentos")
@Validated
@Tag(name = "Documentos", description = "Carpetas, documentos con versiones, publicación en el portal y descarga auditada")
class DocumentosController {

    private final DocumentosService documentos;
    private final CarpetasService carpetas;
    private final PerfilService perfiles;
    private final ContactosCensoService censo;

    DocumentosController(DocumentosService documentos, CarpetasService carpetas, PerfilService perfiles,
            ContactosCensoService censo) {
        this.documentos = documentos;
        this.carpetas = carpetas;
        this.perfiles = perfiles;
        this.censo = censo;
    }

    // --- Carpetas --------------------------------------------------------------------------------

    @GetMapping("/carpetas")
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver las carpetas", description = "Todas, por nombre, con su padre, su nivel y sus documentos.")
    public List<CarpetaVista> carpetas() {
        return carpetas.listar();
    }

    @PostMapping("/carpetas")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Crear una carpeta", description = "Hasta 3 niveles. 409 nombre_repetido; 422 si el padre no vale.")
    public CarpetaVista crearCarpeta(@Valid @RequestBody DatosCarpeta datos) {
        return carpetas.crear(datos);
    }

    @PutMapping("/carpetas/{id}")
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Renombrar o mover una carpeta", description = "Con todo lo que contiene. 422 si quedaría "
            + "dentro de sí misma o con más de 3 niveles.")
    public CarpetaVista cambiarCarpeta(@PathVariable UUID id, @Valid @RequestBody DatosCarpeta datos) {
        return carpetas.actualizar(id, datos);
    }

    @DeleteMapping("/carpetas/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar una carpeta vacía", description = "409 carpeta_no_vacia si tiene documentos o subcarpetas.")
    public void borrarCarpeta(@PathVariable UUID id) {
        carpetas.borrar(id);
    }

    // --- Documentos ------------------------------------------------------------------------------

    @GetMapping
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver los documentos de una carpeta",
            description = "Sin carpeta, los de la raíz. Con búsqueda, por título en toda la biblioteca. De 50 en 50.")
    public PaginaDocumentos listar(@RequestParam(required = false) UUID carpeta,
            @RequestParam(defaultValue = "") @Size(max = 100) String buscar,
            @RequestParam(defaultValue = "0") int pagina) {
        return documentos.listar(carpeta, buscar, pagina);
    }

    @GetMapping("/{id}")
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver un documento", description = "Con destinatarios y versiones. 404 si no es de la entidad.")
    public DocumentoDetalle ver(@PathVariable UUID id) {
        return documentos.detalle(id);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Subir un documento", description = "Datos en JSON y el fichero (PDF, Word, Excel o imagen, "
            + "hasta 20 MB). 413; 422 tipo_fichero_no_permitido o validacion.")
    public DocumentoDetalle crear(@Valid @RequestPart("datos") DatosDocumento datos,
            @RequestPart("fichero") MultipartFile fichero,
            @RequestParam(required = false) @Size(max = 200) String nota) {
        return documentos.crear(datos, fichero, nota);
    }

    @PutMapping("/{id}")
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar un documento", description = "Datos, carpeta y visibilidad. Sacarlo de INTERNO lo "
            + "publica en el portal; volver a INTERNO lo retira.")
    public DocumentoDetalle cambiar(@PathVariable UUID id, @Valid @RequestBody DatosDocumento datos) {
        return documentos.actualizar(id, datos);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar un documento", description = "Con todas sus versiones y ficheros.")
    public void borrar(@PathVariable UUID id) {
        documentos.borrar(id);
    }

    @PostMapping("/alcance")
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "A cuántos llegaría", description = "Personas que verían en el portal un documento con esa "
            + "visibilidad y selección, para confirmar antes de publicar. 422 si la selección no vale.")
    public AlcanceDocumento alcance(@Valid @RequestBody AlcancePedido pedido) {
        return documentos.alcance(pedido);
    }

    @PostMapping(path = "/{id}/versiones", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Subir una versión nueva", description = "Pasa a ser la vigente. 409 max_versiones (20); 413; 422.")
    public DocumentoDetalle subirVersion(@PathVariable UUID id, @RequestPart("fichero") MultipartFile fichero,
            @RequestParam(required = false) @Size(max = 200) String nota) {
        return documentos.subirVersion(id, fichero, nota);
    }

    @DeleteMapping("/{id}/versiones/{versionId}")
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar una versión antigua", description = "409 version_vigente si es la vigente o la única.")
    public DocumentoDetalle borrarVersion(@PathVariable UUID id, @PathVariable UUID versionId) {
        return documentos.borrarVersion(id, versionId);
    }

    @GetMapping("/{id}/versiones/{versionId}/descarga")
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Descargar una versión", description = "Queda auditada. 404 si la versión no es de ese "
            + "documento; 429 si pasa de 60 descargas por minuto.")
    public ResponseEntity<InputStreamResource> descargar(@PathVariable UUID id, @PathVariable UUID versionId) {
        return DescargaFichero.comoAdjunto(documentos.descargar(id, versionId));
    }

    // --- Destinatarios ---------------------------------------------------------------------------

    @GetMapping("/destinatarios/perfiles")
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Perfiles y cargos que se pueden elegir en una selección")
    public List<PerfilResumen> perfiles() {
        return perfiles.perfiles();
    }

    @GetMapping("/destinatarios/hermanos")
    @RequierePermiso(modulo = Modulo.DOCUMENTOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Buscar hermanos activos para la selección",
            description = "Por número o parte del nombre; como mucho 20, solo número y nombre.")
    public List<HermanoReferencia> buscarHermanos(@RequestParam(defaultValue = "") @Size(max = 100) String buscar) {
        return censo.buscarActivos(buscar);
    }
}

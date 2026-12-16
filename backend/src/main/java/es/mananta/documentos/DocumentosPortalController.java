package es.mananta.documentos;

import java.util.List;
import java.util.UUID;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.ficheros.DescargaFichero;
import es.mananta.comun.seguridad.SoloSesion;
import es.mananta.documentos.api.CarpetaPortal;
import es.mananta.documentos.api.DocumentoPortal;
import es.mananta.documentos.api.PaginaDocumentosPortal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Size;

/**
 * Documentos en el portal del hermano (S23). No depende de la matriz: cada persona ve los documentos
 * publicados que le corresponden según su ficha y sus perfiles en la entidad activa, que salen de la sesión.
 */
@RestController
@RequestMapping("/api/portal/documentos")
@Validated
@SoloSesion(motivo = "Portal: cada persona ve solo los documentos publicados para ella, según la membresía de la sesión")
@Tag(name = "Portal del hermano")
class DocumentosPortalController {

    private final DocumentosPortalService documentos;

    DocumentosPortalController(DocumentosPortalService documentos) {
        this.documentos = documentos;
    }

    @GetMapping
    @Operation(summary = "Mis documentos", description = "De una carpeta (sin carpeta, de la raíz) o, con búsqueda, "
            + "de todas. Solo la versión vigente. De 50 en 50.")
    public PaginaDocumentosPortal listar(@RequestParam(required = false) UUID carpeta,
            @RequestParam(defaultValue = "") @Size(max = 100) String buscar,
            @RequestParam(defaultValue = "0") int pagina) {
        return documentos.listar(carpeta, buscar, pagina);
    }

    @GetMapping("/carpetas")
    @Operation(summary = "Carpetas con algún documento para mí")
    public List<CarpetaPortal> carpetas() {
        return documentos.carpetas();
    }

    @GetMapping("/recientes")
    @Operation(summary = "Documentos recientes", description = "Los 3 publicados o actualizados más recientes de los últimos 30 días.")
    public List<DocumentoPortal> recientes() {
        return documentos.recientes();
    }

    @GetMapping("/{id}/descarga")
    @Operation(summary = "Descargar un documento", description = "La versión vigente. Queda auditada. 404 si no "
            + "existe o no me corresponde; 429 si pasa de 60 descargas por minuto.")
    public ResponseEntity<InputStreamResource> descargar(@PathVariable UUID id) {
        return DescargaFichero.comoAdjunto(documentos.descargar(id));
    }
}

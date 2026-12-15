package es.mananta.tablon;

import java.util.UUID;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.ficheros.DescargaFichero;
import es.mananta.comun.seguridad.SoloSesion;
import es.mananta.tablon.api.AnuncioPortal;
import es.mananta.tablon.api.PaginaAnunciosPortal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Tablón en el portal del hermano (S21). No depende de la matriz: cada persona ve los anuncios dirigidos a
 * ella según su ficha y sus perfiles en la entidad activa, que salen de la sesión.
 */
@RestController
@RequestMapping("/api/portal/tablon")
@SoloSesion(motivo = "Portal: cada persona ve solo los anuncios dirigidos a ella, según la membresía de la sesión")
@Tag(name = "Portal del hermano")
class TablonPortalController {

    private final TablonPortalService tablon;

    TablonPortalController(TablonPortalService tablon) {
        this.tablon = tablon;
    }

    @GetMapping
    @Operation(summary = "Mis anuncios", description = "Publicados y vigentes, del más reciente al más antiguo, de 20 en 20.")
    public PaginaAnunciosPortal listar(@RequestParam(defaultValue = "0") int pagina) {
        return tablon.listar(pagina);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Ver un anuncio", description = "404 si no existe, no me corresponde, está caducado o retirado.")
    public AnuncioPortal ver(@PathVariable UUID id) {
        return tablon.detalle(id);
    }

    @GetMapping("/{id}/adjuntos/{ficheroId}")
    @Operation(summary = "Descargar un adjunto de un anuncio que puedo ver")
    public ResponseEntity<InputStreamResource> descargar(@PathVariable UUID id, @PathVariable UUID ficheroId) {
        return DescargaFichero.comoAdjunto(tablon.adjunto(id, ficheroId));
    }
}

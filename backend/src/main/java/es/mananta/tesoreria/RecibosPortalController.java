package es.mananta.tesoreria;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.SoloSesion;
import es.mananta.tesoreria.api.DetalleReciboPortal;
import es.mananta.tesoreria.api.PaginaRecibosPortal;
import es.mananta.tesoreria.api.ResumenRecibosPortal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * «Mis recibos» en el portal del hermano (S32). No depende de la matriz de permisos: cada hermano ve sus recibos y
 * los que paga, según la ficha vinculada a la membresía de la sesión.
 */
@RestController
@RequestMapping("/api/portal/recibos")
@SoloSesion(motivo = "Portal: solo recibos propios o que paga, según la ficha de la sesión")
@Tag(name = "Portal del hermano")
class RecibosPortalController {

    private final RecibosPortalService recibos;
    private final ReciboPdfService pdf;

    RecibosPortalController(RecibosPortalService recibos, ReciboPdfService pdf) {
        this.recibos = recibos;
        this.pdf = pdf;
    }

    @GetMapping
    @Operation(summary = "Mis recibos de un ejercicio",
            description = "Propios y los que pago, sin anulados; 50 por página. 404 sin_ficha.")
    public PaginaRecibosPortal listar(@RequestParam(required = false) Integer ejercicio,
            @RequestParam(defaultValue = "false") boolean soloPendientes,
            @RequestParam(defaultValue = "0") int pagina) {
        return recibos.listar(ejercicio, soloPendientes, pagina);
    }

    @GetMapping("/resumen")
    @Operation(summary = "Lo que tengo pendiente", description = "Número de recibos e importe pendiente. 404 sin_ficha.")
    public ResumenRecibosPortal resumen() {
        return recibos.resumen();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Ver uno de mis recibos", description = "Con sus pagos. 404 si no existe o no me toca.")
    public DetalleReciboPortal detalle(@PathVariable UUID id) {
        return recibos.detalle(id);
    }

    @GetMapping("/{id}/pdf")
    @Operation(summary = "Uno de mis recibos en PDF", description = "30 por minuto y usuario. Queda auditado.")
    public ResponseEntity<byte[]> pdf(@PathVariable UUID id) {
        ReciboPdfService.Pdf p = pdf.delPortal(id);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).contentLength(p.contenido().length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(p.nombre(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(p.contenido());
    }
}

package es.mananta.facturacion;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.facturacion.api.DatosAnulacionFactura;
import es.mananta.facturacion.api.DatosFactura;
import es.mananta.facturacion.api.DatosRectificacion;
import es.mananta.facturacion.api.DeclaracionResponsable;
import es.mananta.facturacion.api.EstadoFacturacion;
import es.mananta.facturacion.api.FacturaDetalle;
import es.mananta.facturacion.api.PaginaFacturas;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Facturas emitidas con VeriFactu (S43). Con la facturación apagada en la aplicación, o el módulo apagado en la entidad,
 * todo da 404.
 */
@RestController
@RequestMapping("/api/facturacion")
@Tag(name = "Facturación", description = "Facturas emitidas con VeriFactu")
class FacturasEmitidasController {

    private final FacturasService facturas;

    FacturasEmitidasController(FacturasService facturas) {
        this.facturas = facturas;
    }

    @GetMapping("/facturas")
    @RequierePermiso(modulo = Modulo.FACTURACION, nivel = NivelPermiso.VER)
    @Operation(summary = "Facturas de un año", description = "50 por página, más recientes primero; año actual si no se indica.")
    public PaginaFacturas listar(@RequestParam(required = false) Integer anio,
            @RequestParam(defaultValue = "0") int pagina) {
        return facturas.listar(anio, pagina);
    }

    @GetMapping("/facturas/{id}")
    @RequierePermiso(modulo = Modulo.FACTURACION, nivel = NivelPermiso.VER)
    @Operation(summary = "Una factura", description = "Con solo VER, el NIF va enmascarado y sin domicilio.")
    public FacturaDetalle ver(@PathVariable UUID id) {
        return facturas.ver(id);
    }

    @PostMapping("/facturas")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.FACTURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Emitir una factura",
            description = "Repetir la misma clave devuelve la factura ya emitida. 422 datos_fiscales_incompletos.")
    public FacturaDetalle emitir(@Valid @RequestBody DatosFactura datos) {
        return facturas.emitir(datos);
    }

    @PostMapping("/facturas/{id}/rectificar")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.FACTURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Rectificar una factura por diferencias",
            description = "409 factura_no_rectificable, factura_anulada o factura_sin_respuesta.")
    public FacturaDetalle rectificar(@PathVariable UUID id, @Valid @RequestBody DatosRectificacion datos) {
        return facturas.rectificar(id, datos);
    }

    @PostMapping("/facturas/{id}/anular")
    @RequierePermiso(modulo = Modulo.FACTURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Anular una factura emitida por error",
            description = "409 factura_anulada, factura_sin_respuesta o factura_con_rectificativas.")
    public FacturaDetalle anular(@PathVariable UUID id, @Valid @RequestBody DatosAnulacionFactura datos) {
        return facturas.anular(id, datos.motivo());
    }

    @PostMapping("/facturas/{id}/reenviar")
    @RequierePermiso(modulo = Modulo.FACTURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Reenviar a Hacienda una factura rechazada o aceptada con errores",
            description = "409 factura_no_rechazada o factura_sin_respuesta.")
    public FacturaDetalle reenviar(@PathVariable UUID id) {
        return facturas.reenviar(id);
    }

    @GetMapping("/facturas/{id}/pdf")
    @RequierePermiso(modulo = Modulo.FACTURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Factura en PDF con su código QR",
            description = "Lleva NIF y domicilio: exige EDITAR. 20 por minuto y usuario. Queda auditado.")
    public ResponseEntity<byte[]> pdf(@PathVariable UUID id) {
        FacturasService.Descarga d = facturas.pdf(id);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).contentLength(d.contenido().length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(d.nombre(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(d.contenido());
    }

    @GetMapping("/estado")
    @RequierePermiso(modulo = Modulo.FACTURACION, nivel = NivelPermiso.VER)
    @Operation(summary = "Estado del envío a Hacienda", description = "Pendientes, rechazados e incidencia en curso.")
    public EstadoFacturacion estado() {
        return facturas.estado();
    }

    @GetMapping("/declaracion-responsable")
    @RequierePermiso(modulo = Modulo.FACTURACION, nivel = NivelPermiso.VER)
    @Operation(summary = "Declaración responsable del sistema de facturación")
    public DeclaracionResponsable declaracion() {
        return facturas.declaracion();
    }
}

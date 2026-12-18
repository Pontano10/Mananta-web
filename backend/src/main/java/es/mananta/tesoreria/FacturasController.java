package es.mananta.tesoreria;

import java.time.LocalDate;
import java.util.UUID;

import org.springframework.core.io.InputStreamResource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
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
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.tesoreria.api.ConfiguracionFacturas;
import es.mananta.tesoreria.api.DatosAnulacion;
import es.mananta.tesoreria.api.DatosArchivo;
import es.mananta.tesoreria.api.DatosFactura;
import es.mananta.tesoreria.api.DatosPagoFactura;
import es.mananta.tesoreria.api.DatosProveedor;
import es.mananta.tesoreria.api.EstadoFactura;
import es.mananta.tesoreria.api.FacturaDetalle;
import es.mananta.tesoreria.api.PaginaFacturas;
import es.mananta.tesoreria.api.PaginaProveedores;
import es.mananta.tesoreria.api.ProveedorVista;
import es.mananta.tesoreria.api.ResumenVencimientos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

/** Proveedores y facturas recibidas de la entidad activa (S34). */
@RestController
@Validated
@RequestMapping("/api/tesoreria")
@Tag(name = "Tesorería: proveedores y facturas", description = "Proveedores, facturas recibidas, pagos y vencimientos")
class FacturasController {

    private final ProveedoresService proveedores;
    private final FacturasRecibidasService facturas;

    FacturasController(ProveedoresService proveedores, FacturasRecibidasService facturas) {
        this.proveedores = proveedores;
        this.facturas = facturas;
    }

    // --- Proveedores ------------------------------------------------------------------------------

    @GetMapping("/proveedores")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Proveedores", description = "Por nombre, de 50 en 50. Sin archivados salvo que se pidan.")
    public PaginaProveedores proveedores(@RequestParam(defaultValue = "") @Size(max = 100) String q,
            @RequestParam(defaultValue = "false") boolean archivados, @RequestParam(defaultValue = "0") int pagina) {
        return proveedores.listar(q, archivados, pagina);
    }

    @GetMapping("/proveedores/{id}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Un proveedor", description = "IBAN enmascarado. 404 si no es de la entidad.")
    public ProveedorVista proveedor(@PathVariable UUID id) {
        return proveedores.detalle(id);
    }

    @PostMapping("/proveedores")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Nuevo proveedor", description = "409 nif_repetido; 422 validacion o categoria_no_valida.")
    public ProveedorVista crearProveedor(@Valid @RequestBody DatosProveedor datos) {
        return proveedores.crear(datos);
    }

    @PutMapping("/proveedores/{id}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar un proveedor", description = "404; 409 nif_repetido o conflicto; 422.")
    public ProveedorVista modificarProveedor(@PathVariable UUID id, @Valid @RequestBody DatosProveedor datos) {
        return proveedores.modificar(id, datos);
    }

    @PostMapping("/proveedores/{id}/archivo")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Archivar o recuperar un proveedor", description = "Sus facturas siguen ahí. 404.")
    public ProveedorVista archivarProveedor(@PathVariable UUID id, @Valid @RequestBody DatosArchivo datos) {
        return proveedores.archivar(id, datos.archivada());
    }

    // --- Facturas ---------------------------------------------------------------------------------

    @GetMapping("/facturas")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Facturas recibidas", description = "Por vencimiento, de 50 en 50, con los importes pendiente "
            + "y vencido del filtro.")
    public PaginaFacturas facturas(@RequestParam(required = false) EstadoFactura estado,
            @RequestParam(required = false) UUID proveedor, @RequestParam(defaultValue = "false") boolean vencidas,
            @RequestParam(defaultValue = "false") boolean proximas,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(defaultValue = "") @Size(max = 100) String q, @RequestParam(defaultValue = "0") int pagina) {
        return facturas.listar(new FacturasRecibidasService.Filtro(estado, proveedor, vencidas, proximas, desde, hasta, q),
                pagina);
    }

    @GetMapping("/facturas/resumen-vencimientos")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Facturas vencidas y que vencen pronto", description = "Para la tarjeta de Tesorería.")
    public ResumenVencimientos resumen() {
        return facturas.resumen();
    }

    @GetMapping("/facturas/configuracion")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Días de antelación del aviso de vencimientos")
    public ConfiguracionFacturas configuracion() {
        return facturas.configuracion();
    }

    @PutMapping("/facturas/configuracion")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar los días del aviso", description = "0 apaga el correo. 422 fuera de 0–60.")
    public ConfiguracionFacturas configurar(@Valid @RequestBody ConfiguracionFacturas datos) {
        return facturas.configurar(datos);
    }

    @GetMapping("/facturas/{id}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Una factura", description = "Con su fichero y sus pagos. 404 si no es de la entidad.")
    public FacturaDetalle factura(@PathVariable UUID id) {
        return facturas.detalle(id);
    }

    @PostMapping(path = "/facturas", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Registrar una factura", description = "Datos en JSON y, si se tiene, el fichero (PDF, JPEG o "
            + "PNG, hasta 10 MB). 409 factura_repetida; 413; 422 proveedor_no_valido, categoria_no_valida, "
            + "tipo_fichero_no_permitido o validacion.")
    public FacturaDetalle crear(@Valid @RequestPart("datos") DatosFactura datos,
            @RequestPart(name = "fichero", required = false) MultipartFile fichero) {
        return facturas.crear(datos, fichero);
    }

    @PutMapping("/facturas/{id}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar una factura", description = "Pendiente: todo. Pagada o anulada: solo la nota "
            + "(409 factura_no_pendiente). 409 factura_repetida o conflicto; 422.")
    public FacturaDetalle modificar(@PathVariable UUID id, @Valid @RequestBody DatosFactura datos) {
        return facturas.modificar(id, datos);
    }

    @PutMapping(path = "/facturas/{id}/fichero", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Poner o sustituir el fichero", description = "El anterior se borra. 409 factura_anulada; 413; 422.")
    public FacturaDetalle cambiarFichero(@PathVariable UUID id, @RequestPart("fichero") MultipartFile fichero) {
        return facturas.cambiarFichero(id, fichero);
    }

    @GetMapping("/facturas/{id}/fichero")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Descargar el fichero", description = "Queda auditado. 404 sin fichero; 429 a partir de 60 por minuto.")
    public ResponseEntity<InputStreamResource> descargar(@PathVariable UUID id) {
        return DescargaFichero.comoAdjunto(facturas.descargar(id));
    }

    @PostMapping("/facturas/{id}/anulacion")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Anular una factura pendiente", description = "Con motivo. 409 factura_no_pendiente o conflicto.")
    public FacturaDetalle anular(@PathVariable UUID id, @Valid @RequestBody DatosAnulacion datos) {
        return facturas.anular(id, datos.motivo(), datos.version());
    }

    @PostMapping("/facturas/{id}/pago")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Pagar una factura", description = "Por el total: registra el pago y un gasto en el libro. "
            + "409 factura_no_pendiente, ejercicio_cerrado o conflicto; 422 cuenta_no_valida o fecha futura.")
    public FacturaDetalle pagar(@PathVariable UUID id, @Valid @RequestBody DatosPagoFactura datos) {
        return facturas.pagar(id, datos);
    }

    @PostMapping("/facturas/{id}/pago/deshacer")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Deshacer el pago", description = "Con motivo: deja un gasto negativo con fecha de hoy y la "
            + "factura vuelve a pendiente. 409 factura_no_pagada o conflicto.")
    public FacturaDetalle deshacerPago(@PathVariable UUID id, @Valid @RequestBody DatosAnulacion datos) {
        return facturas.deshacerPago(id, datos.motivo(), datos.version());
    }
}

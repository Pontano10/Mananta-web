package es.mananta.tesoreria;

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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.tesoreria.api.ConfiguracionRemesas;
import es.mananta.tesoreria.api.DatosAnulacion;
import es.mananta.tesoreria.api.DatosConfiguracionRemesas;
import es.mananta.tesoreria.api.DatosRemesa;
import es.mananta.tesoreria.api.DatosVistaPreviaRemesa;
import es.mananta.tesoreria.api.DetalleRemesa;
import es.mananta.tesoreria.api.PaginaRemesas;
import es.mananta.tesoreria.api.VistaPreviaRemesa;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Remesas SEPA de la entidad activa (S30). Las descargas llevan IBAN completos y exigen EDITAR. */
@RestController
@RequestMapping("/api/tesoreria/remesas")
@Tag(name = "Tesorería: remesas", description = "Adeudos SEPA pain.008 o relación de cargos para el banco")
class RemesasController {

    private static final MediaType XLSX = MediaType
            .parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final RemesasService remesas;
    private final DescargasRemesaService descargas;

    RemesasController(RemesasService remesas, DescargasRemesaService descargas) {
        this.remesas = remesas;
        this.descargas = descargas;
    }

    @GetMapping("/configuracion")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Forma de envío por defecto y fechas de cobro posibles")
    public ConfiguracionRemesas configuracion() {
        return remesas.configuracion();
    }

    @PutMapping("/configuracion")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar la forma de envío que se propone en cada remesa")
    public ConfiguracionRemesas configurar(@Valid @RequestBody DatosConfiguracionRemesas datos) {
        return remesas.configurar(datos.formaEnvio(), datos.gastosDevolucion());
    }

    @PostMapping("/vista-previa")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Ver qué cargos tendría la remesa y qué recibos se quedan fuera",
            description = "422 fecha_cobro_invalida, datos_acreedor_incompletos o sin_recibos_remesables.")
    public VistaPreviaRemesa vistaPrevia(@Valid @RequestBody DatosVistaPreviaRemesa datos) {
        return remesas.vistaPrevia(datos);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Generar la remesa",
            description = "409 recibos_cambiados si no coincide con la vista previa; 422 como la vista previa y remesa_demasiado_grande.")
    public DetalleRemesa generar(@Valid @RequestBody DatosRemesa datos) {
        return remesas.generar(datos);
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Remesas de la entidad, más recientes primero")
    public PaginaRemesas listar(@RequestParam(defaultValue = "0") int pagina) {
        return remesas.listar(pagina);
    }

    @GetMapping("/{id}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Una remesa con sus cargos y recibos", description = "IBAN enmascarado. 404.")
    public DetalleRemesa detalle(@PathVariable UUID id) {
        return remesas.detalle(id);
    }

    @PostMapping("/{id}/carga")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Marcar la remesa como cargada: sus recibos quedan cobrados",
            description = "409 remesa_no_generada; 422 antes_de_fecha_cobro.")
    public DetalleRemesa cargar(@PathVariable UUID id) {
        return remesas.cargar(id);
    }

    @PostMapping("/{id}/anulacion")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Anular una remesa generada: sus recibos vuelven a pendientes",
            description = "409 remesa_no_generada; 409 remesa_descargada si ya se descargó o llegó su fecha de cobro "
                    + "y no viene confirmado.")
    public DetalleRemesa anular(@PathVariable UUID id, @Valid @RequestBody DatosAnulacion datos) {
        return remesas.anular(id, datos.motivo(), Boolean.TRUE.equals(datos.confirmado()));
    }

    @GetMapping("/{id}/xml")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Fichero SEPA pain.008", description = "IBAN completos. 409 remesa_manual; 429. Queda auditado.")
    public ResponseEntity<byte[]> xml(@PathVariable UUID id) {
        RemesasService.Descarga d = descargas.xml(id);
        return descarga(d, MediaType.APPLICATION_XML);
    }

    @GetMapping("/{id}/relacion")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Relación de cargos en Excel o PDF para el envío manual",
            description = "IBAN completos. 429. Queda auditado.")
    public ResponseEntity<byte[]> relacion(@PathVariable UUID id,
            @RequestParam(defaultValue = "XLSX") DescargasRemesaService.Formato formato) {
        RemesasService.Descarga d = descargas.relacion(id, formato);
        return descarga(d, formato == DescargasRemesaService.Formato.PDF ? MediaType.APPLICATION_PDF : XLSX);
    }

    private static ResponseEntity<byte[]> descarga(RemesasService.Descarga d, MediaType tipo) {
        return ResponseEntity.ok().contentType(tipo).contentLength(d.contenido().length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(d.nombre(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(d.contenido());
    }
}

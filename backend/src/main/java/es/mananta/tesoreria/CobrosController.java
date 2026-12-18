package es.mananta.tesoreria;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.tesoreria.api.DatosAnulacion;
import es.mananta.tesoreria.api.DatosCobro;
import es.mananta.tesoreria.api.DatosCobroConjunto;
import es.mananta.tesoreria.api.DatosPdfRecibos;
import es.mananta.tesoreria.api.DetalleRecibo;
import es.mananta.tesoreria.api.PaginaMorosidad;
import es.mananta.tesoreria.api.ReciboVista;
import es.mananta.tesoreria.api.ResultadoCobro;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Cobros manuales, anulaciones, recibo en PDF y morosidad de la entidad activa (S29). */
@RestController
@RequestMapping("/api/tesoreria")
@Tag(name = "Tesorería: cobros y morosidad", description = "Cobros en efectivo o transferencia, anulaciones, PDF y pendientes")
class CobrosController {

    private static final MediaType XLSX = MediaType
            .parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final CobrosService cobros;
    private final RecibosService recibos;
    private final ReciboPdfService pdf;
    private final MorosidadService morosidad;

    CobrosController(CobrosService cobros, RecibosService recibos, ReciboPdfService pdf, MorosidadService morosidad) {
        this.cobros = cobros;
        this.recibos = recibos;
        this.pdf = pdf;
        this.morosidad = morosidad;
    }

    @GetMapping("/recibos/{id}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver un recibo con sus cobros", description = "404 si no es de la entidad activa.")
    public DetalleRecibo detalle(@PathVariable UUID id) {
        return recibos.detalle(id);
    }

    @PostMapping("/recibos/{id}/cobros")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Registrar un cobro",
            description = "Sin importe se cobra lo pendiente. 409 recibo_no_cobrable o conflicto; 422 importe_excede_pendiente, fecha_no_valida.")
    public ResultadoCobro cobrar(@PathVariable UUID id, @Valid @RequestBody DatosCobro datos) {
        return cobros.cobrar(id, datos);
    }

    @PostMapping("/cobros/conjunto")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cobrar lo pendiente de varios recibos del mismo pagador",
            description = "Hasta 100, todos o ninguno. 422 pagadores_distintos o recibo_no_encontrado.")
    public ResultadoCobro conjunto(@Valid @RequestBody DatosCobroConjunto datos) {
        return cobros.cobrarConjunto(datos);
    }

    @PostMapping("/cobros/{id}/anulacion")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Anular un cobro con motivo", description = "404; 409 cobro_ya_anulado.")
    public ResultadoCobro anularCobro(@PathVariable UUID id, @Valid @RequestBody DatosAnulacion datos) {
        return cobros.anularCobro(id, datos);
    }

    @PostMapping("/recibos/{id}/anulacion")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Anular un recibo con motivo",
            description = "404; 409 recibo_con_cobros, recibo_ya_anulado o conflicto.")
    public ResultadoCobro anularRecibo(@PathVariable UUID id, @Valid @RequestBody DatosAnulacion datos) {
        return cobros.anularRecibo(id, datos);
    }

    @PostMapping("/hermanos/{id}/recibos-pendientes/anulacion")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Anular los recibos pendientes de un hermano de baja",
            description = "404; 409 hermano_no_de_baja.")
    public ResultadoCobro anularPendientes(@PathVariable UUID id, @Valid @RequestBody DatosAnulacion datos) {
        return cobros.anularPendientesDeBaja(id, datos);
    }

    @GetMapping("/recibos/{id}/pdf")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Recibo en PDF", description = "30 por minuto y usuario. Queda auditado.")
    public ResponseEntity<byte[]> pdfUno(@PathVariable UUID id) {
        ReciboPdfService.Pdf p = pdf.uno(id);
        return descarga(p.contenido(), p.nombre(), MediaType.APPLICATION_PDF);
    }

    @PostMapping("/recibos/pdf")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Varios recibos en un solo PDF", description = "Hasta 200. 422 recibo_no_encontrado.")
    public ResponseEntity<byte[]> pdfVarios(@Valid @RequestBody DatosPdfRecibos datos) {
        ReciboPdfService.Pdf p = pdf.varios(datos.recibos());
        return descarga(p.contenido(), p.nombre(), MediaType.APPLICATION_PDF);
    }

    @GetMapping("/morosidad")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Pagadores con recibos vencidos", description = "50 por página; vencidos a la fecha (hoy por defecto).")
    public PaginaMorosidad morosidad(@RequestParam(required = false) Integer ejercicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(defaultValue = "0") int pagina) {
        return morosidad.listar(ejercicio, hasta, pagina);
    }

    @GetMapping("/morosidad/excel")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Morosidad en Excel", description = "Con los tramos de antigüedad. 10 descargas de informes por minuto y usuario. Queda auditado.")
    public ResponseEntity<byte[]> excel(@RequestParam(required = false) Integer ejercicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return descarga(morosidad.excel(ejercicio, hasta), MorosidadService.nombreExcel(hasta), XLSX);
    }

    @GetMapping("/morosidad/pdf")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Morosidad en PDF", description = "Con los tramos de antigüedad. 10 descargas de informes por minuto y usuario. Queda auditado.")
    public ResponseEntity<byte[]> morosidadPdf(@RequestParam(required = false) Integer ejercicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        InformesTesoreriaService.Descarga d = morosidad.pdf(ejercicio, hasta);
        return descarga(d.contenido(), d.nombre(), MediaType.APPLICATION_PDF);
    }

    @GetMapping("/morosidad/{pagadorId}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Recibos vencidos de un pagador", description = "404 si no es de la entidad activa.")
    public List<ReciboVista> deUnPagador(@PathVariable UUID pagadorId,
            @RequestParam(required = false) Integer ejercicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return morosidad.deUnPagador(pagadorId, ejercicio, hasta);
    }

    private static ResponseEntity<byte[]> descarga(byte[] contenido, String nombre, MediaType tipo) {
        return ResponseEntity.ok().contentType(tipo).contentLength(contenido.length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(nombre, StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(contenido);
    }
}

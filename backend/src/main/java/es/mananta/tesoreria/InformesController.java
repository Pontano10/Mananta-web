package es.mananta.tesoreria;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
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

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.tesoreria.InformesTesoreriaService.Descarga;
import es.mananta.tesoreria.InformesTesoreriaService.Formato;
import es.mananta.tesoreria.api.Comparativa;
import es.mananta.tesoreria.api.EstadoTesoreria;
import es.mananta.tesoreria.api.InformeResultados;
import es.mananta.tesoreria.api.TipoMovimiento;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Informes de tesorería de la entidad activa (S35) y su descarga en Excel y PDF; también el libro en Excel. */
@RestController
@RequestMapping("/api/tesoreria")
@Tag(name = "Tesorería: informes", description = "Cuenta de ingresos y gastos, estado de tesorería y comparativa entre ejercicios")
class InformesController {

    private static final MediaType XLSX = MediaType
            .parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final InformesTesoreriaService informes;

    InformesController(InformesTesoreriaService informes) {
        this.informes = informes;
    }

    @GetMapping("/informes/resultados")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Cuenta de ingresos y gastos",
            description = "Por categoría y por meses, con el ejercicio anterior al lado. Sin ejercicio, el actual. 404 ejercicio_no_encontrado; 422 cuenta_no_valida.")
    public InformeResultados resultados(@RequestParam(required = false) Integer ejercicio,
            @RequestParam(required = false) UUID cuenta) {
        return informes.resultados(ejercicio, cuenta);
    }

    @GetMapping("/informes/estado")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Estado de tesorería", description = "Saldos por cuenta, pendiente de cobro y de pago. 404 ejercicio_no_encontrado.")
    public EstadoTesoreria estado(@RequestParam(required = false) Integer ejercicio) {
        return informes.estado(ejercicio);
    }

    @GetMapping("/informes/comparativa")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Comparativa entre ejercicios",
            description = "Hasta 5 ejercicios seguidos; por defecto el actual y los 2 anteriores. 400 demasiados_ejercicios; 404.")
    public Comparativa comparativa(@RequestParam(required = false) Integer desde,
            @RequestParam(required = false) Integer hasta) {
        return informes.comparativa(desde, hasta);
    }

    @GetMapping("/informes/resultados/{formato}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Cuenta de ingresos y gastos en Excel o PDF",
            description = "formato: excel o pdf. meses=true añade los meses al PDF. 10 descargas de informes por minuto. Auditado.")
    public ResponseEntity<byte[]> resultadosDescarga(@PathVariable String formato,
            @RequestParam(required = false) Integer ejercicio, @RequestParam(required = false) UUID cuenta,
            @RequestParam(defaultValue = "false") boolean meses) {
        Formato f = formato(formato);
        return descarga(informes.resultadosDescarga(ejercicio, cuenta, meses, f), f);
    }

    @GetMapping("/informes/estado/{formato}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Estado de tesorería en Excel o PDF", description = "formato: excel o pdf. 10 descargas por minuto. Auditado.")
    public ResponseEntity<byte[]> estadoDescarga(@PathVariable String formato,
            @RequestParam(required = false) Integer ejercicio) {
        Formato f = formato(formato);
        return descarga(informes.estadoDescarga(ejercicio, f), f);
    }

    @GetMapping("/informes/comparativa/{formato}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Comparativa en Excel o PDF", description = "formato: excel o pdf. 10 descargas por minuto. Auditado.")
    public ResponseEntity<byte[]> comparativaDescarga(@PathVariable String formato,
            @RequestParam(required = false) Integer desde, @RequestParam(required = false) Integer hasta) {
        Formato f = formato(formato);
        return descarga(informes.comparativaDescarga(desde, hasta, f), f);
    }

    @GetMapping("/movimientos/excel")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Libro en Excel",
            description = "Con los mismos filtros que el libro; hasta 20.000 movimientos (422 demasiadas_filas). 10 descargas por minuto. Auditado.")
    public ResponseEntity<byte[]> libroExcel(@RequestParam(required = false) Integer ejercicio,
            @RequestParam(required = false) UUID cuenta, @RequestParam(required = false) TipoMovimiento tipo,
            @RequestParam(required = false) UUID categoria, @RequestParam(required = false) String origen,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(required = false) String q) {
        return descarga(informes.libroExcel(
                new LibroService.Filtro(ejercicio, cuenta, tipo, categoria, origen, desde, hasta, q)), Formato.EXCEL);
    }

    private static Formato formato(String formato) {
        return switch (formato) {
            case "excel" -> Formato.EXCEL;
            case "pdf" -> Formato.PDF;
            default -> throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        };
    }

    private static ResponseEntity<byte[]> descarga(Descarga d, Formato formato) {
        return ResponseEntity.ok().contentType(formato == Formato.PDF ? MediaType.APPLICATION_PDF : XLSX)
                .contentLength(d.contenido().length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(d.nombre(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(d.contenido());
    }
}

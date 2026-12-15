package es.mananta.censo;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import es.mananta.censo.ImportacionService.ImportacionConErrores;
import es.mananta.censo.api.FiltroEstado;
import es.mananta.censo.api.InformeImportacion;
import es.mananta.censo.api.OrdenCenso;
import es.mananta.censo.api.ResultadoImportacion;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.error.Problemas;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Importación desde Excel o CSV y exportación a Excel del censo de la entidad activa (S18). */
@RestController
@Tag(name = "Censo: importación y exportación", description = "Carga del censo desde un fichero y descarga en Excel")
class ImportacionCensoController {

    static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ImportacionService importacion;
    private final ExportacionCensoService exportacion;

    ImportacionCensoController(ImportacionService importacion, ExportacionCensoService exportacion) {
        this.importacion = importacion;
        this.exportacion = exportacion;
    }

    @GetMapping("/api/censo/importacion/plantilla")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Descargar la plantilla de importación",
            description = "Excel con las columnas, una hoja de instrucciones y las categorías de la entidad.")
    public ResponseEntity<byte[]> plantilla() {
        return adjunto(importacion.plantilla(), "plantilla-censo.xlsx");
    }

    @PostMapping(path = "/api/censo/importacion/validacion", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Validar un fichero sin importarlo",
            description = "Excel (.xlsx) o CSV de hasta 5 MB y 5.000 filas. No guarda nada: devuelve qué filas se "
                    + "darían de alta, cuáles ya están en el censo y los errores por fila y columna.")
    public InformeImportacion validar(@RequestPart("fichero") MultipartFile fichero) {
        return importacion.validar(bytes(fichero));
    }

    @PostMapping(path = "/api/censo/importacion", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Importar un fichero validado",
            description = "Hay que enviar el mismo fichero y la huella que devolvió la validación. Da de alta todas "
                    + "las filas nuevas en una transacción, o ninguna si queda algún error (422 con el informe).")
    public ResultadoImportacion importar(@RequestPart("fichero") MultipartFile fichero,
            @RequestParam("huella") @Pattern(regexp = "^[0-9a-fA-F]{64}$") String huella) {
        return importacion.importar(bytes(fichero), huella);
    }

    @GetMapping("/api/censo/exportacion")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    @Operation(summary = "Exportar el censo a Excel",
            description = "Con los mismos filtros que la lista. La cuenta sale enmascarada. Queda auditado.")
    public ResponseEntity<byte[]> exportar(@RequestParam(required = false) @Size(max = 100) String buscar,
            @RequestParam(defaultValue = "TODOS") FiltroEstado estado,
            @RequestParam(defaultValue = "NUMERO") OrdenCenso orden,
            @RequestParam(required = false) UUID categoria) {
        return adjunto(exportacion.exportar(buscar, estado, orden, categoria), ExportacionCensoService.nombreFichero());
    }

    /** El informe acompaña al error para que la pantalla pueda enseñar qué falla. */
    @ExceptionHandler(ImportacionConErrores.class)
    ProblemDetail conErrores(ImportacionConErrores e) {
        ProblemDetail problema = Problemas.de(CodigoError.IMPORTACION_CON_ERRORES);
        problema.setProperty("informe", e.informe());
        return problema;
    }

    private static byte[] bytes(MultipartFile fichero) {
        if (fichero.getSize() > LectorFicheroCenso.TAMANO_MAXIMO) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_DEMASIADO_GRANDE,
                    "El fichero no puede pasar de 5 MB. Divídelo en varios más pequeños.");
        }
        try {
            return fichero.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static ResponseEntity<byte[]> adjunto(byte[] contenido, String nombre) {
        return ResponseEntity.ok()
                .contentType(XLSX)
                .contentLength(contenido.length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(nombre, StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(contenido);
    }
}

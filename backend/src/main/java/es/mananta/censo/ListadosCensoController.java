package es.mananta.censo;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.censo.api.ColumnaListado;
import es.mananta.censo.api.FiltroCenso;
import es.mananta.censo.api.RecuentoCenso;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Listado PDF, etiquetas y recuento del censo con los filtros de la lista (S19). */
@RestController
@Tag(name = "Censo: listados", description = "Listados en PDF y etiquetas del censo de la entidad activa")
class ListadosCensoController {

    private final ListadosCensoService listados;

    ListadosCensoController(ListadosCensoService listados) {
        this.listados = listados;
    }

    @GetMapping("/api/censo/recuento")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    @Operation(summary = "Contar los hermanos de un filtro",
            description = "Cuántos salen, cuántos no tienen dirección y cuántas etiquetas saldrían (con «porFamilia»).")
    public RecuentoCenso recuento(@ParameterObject @ModelAttribute FiltroCenso filtro,
            @RequestParam(defaultValue = "false") boolean porFamilia) {
        return listados.recuento(filtro, porFamilia);
    }

    @GetMapping("/api/censo/listado")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    @Operation(summary = "Listado del censo en PDF",
            description = "Con los filtros de la lista (hasta 5.000 hermanos) y de 1 a 8 columnas. Nunca lleva IBAN. "
                    + "Queda auditado.")
    public ResponseEntity<byte[]> listado(@ParameterObject @ModelAttribute FiltroCenso filtro,
            @RequestParam(required = false) List<ColumnaListado> columnas,
            @RequestParam(required = false) String titulo) {
        return pdf(listados.listado(filtro, columnas, titulo), ListadosCensoService.nombreListado());
    }

    @GetMapping("/api/censo/etiquetas")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    @Operation(summary = "Etiquetas para sobres en PDF",
            description = "Hojas A4 de 3 × 8 etiquetas de 70 × 37 mm de los hermanos del filtro que tienen dirección, "
                    + "desde la posición «inicio» (1–24). Queda auditado.")
    public ResponseEntity<byte[]> etiquetas(@ParameterObject @ModelAttribute FiltroCenso filtro,
            @RequestParam(defaultValue = "1") int inicio,
            @RequestParam(defaultValue = "false") boolean porFamilia) {
        return pdf(listados.etiquetas(filtro, inicio, porFamilia), ListadosCensoService.nombreEtiquetas());
    }

    private static ResponseEntity<byte[]> pdf(byte[] contenido, String nombre) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(contenido.length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(nombre, StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(contenido);
    }
}

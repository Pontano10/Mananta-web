package es.mananta.secretaria;

import java.util.List;
import java.util.UUID;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.ficheros.DescargaFichero;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.secretaria.api.ActaDetalle;
import es.mananta.secretaria.api.DatosActa;
import es.mananta.secretaria.api.DatosAprobacion;
import es.mananta.secretaria.api.DatosDiligencia;
import es.mananta.secretaria.api.EstadoActa;
import es.mananta.secretaria.api.PaginaActas;
import es.mananta.secretaria.api.PendienteActa;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Actas y libro de actas (S25). Leer exige {@code SECRETARIA:VER}; todo lo demás, {@code EDITAR}. */
@RestController
@RequestMapping("/api/secretaria")
@Tag(name = "Secretaría", description = "Actas: redactar, aprobar, diligencias, PDF y libro de actas")
class ActasController {

    private final ActasService actas;

    ActasController(ActasService actas) {
        this.actas = actas;
    }

    @GetMapping("/actas")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Libro de actas", description = "De 50 en 50, de la más reciente a la más antigua; por año y estado.")
    public PaginaActas listar(@RequestParam(required = false) Integer anio,
            @RequestParam(required = false) EstadoActa estado, @RequestParam(defaultValue = "0") int pagina) {
        return actas.listar(anio, estado, pagina);
    }

    @GetMapping("/actas/pendientes")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Convocatorias celebradas sin acta")
    public List<PendienteActa> pendientes() {
        return actas.pendientes();
    }

    @GetMapping("/actas/libro")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Descargar el libro de actas del año", description = "PDF con índice y las actas aprobadas. "
            + "422 si no hay ninguna; 429 si se pide demasiadas veces.")
    public ResponseEntity<InputStreamResource> libro(@RequestParam int anio) {
        return DescargaFichero.comoAdjunto(actas.libro(anio));
    }

    @GetMapping("/actas/{id}")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver un acta", description = "Con los datos de la reunión y sus diligencias. 404 si no es de la entidad.")
    public ActaDetalle ver(@PathVariable UUID id) {
        return actas.detalle(id);
    }

    @GetMapping("/actas/{id}/pdf")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Descargar el acta en PDF", description = "Aprobada, el PDF definitivo; en borrador, con la marca "
            + "«BORRADOR». 429 si se pide demasiadas veces.")
    public ResponseEntity<InputStreamResource> pdf(@PathVariable UUID id) {
        return DescargaFichero.comoAdjunto(actas.pdf(id));
    }

    @PostMapping("/convocatorias/{id}/acta")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Redactar el acta de una convocatoria", description = "Solo celebrada (409 estado_no_valido); "
            + "una por convocatoria (409 ya_tiene_acta).")
    public ActaDetalle crear(@PathVariable UUID id) {
        return actas.crear(id);
    }

    @PutMapping("/actas/{id}")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Guardar el borrador", description = "409 acta_aprobada si ya está aprobada; 409 conflicto si "
            + "otra persona la cambió.")
    public ActaDetalle guardar(@PathVariable UUID id, @Valid @RequestBody DatosActa datos) {
        return actas.guardar(id, datos);
    }

    @PostMapping("/actas/{id}/aprobar")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Aprobar el acta", description = "Le da número y guarda el PDF definitivo. Después no se puede "
            + "modificar ni borrar.")
    public ActaDetalle aprobar(@PathVariable UUID id, @Valid @RequestBody DatosAprobacion datos) {
        return actas.aprobar(id, datos);
    }

    @PostMapping("/actas/{id}/diligencias")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Añadir una diligencia", description = "Solo a un acta aprobada; no se puede cambiar ni borrar.")
    public ActaDetalle diligencia(@PathVariable UUID id, @Valid @RequestBody DatosDiligencia datos) {
        return actas.anadirDiligencia(id, datos.texto());
    }

    @DeleteMapping("/actas/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar un borrador", description = "409 acta_aprobada si ya está aprobada.")
    public void borrar(@PathVariable UUID id) {
        actas.borrar(id);
    }
}

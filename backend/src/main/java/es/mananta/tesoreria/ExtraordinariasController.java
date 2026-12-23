package es.mananta.tesoreria;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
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

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.tesoreria.api.DatosCuotaExtra;
import es.mananta.tesoreria.api.DatosHermanosCuotaExtra;
import es.mananta.tesoreria.api.HermanoCuotaExtra;
import es.mananta.tesoreria.api.PaginaConvocatoriasCobrables;
import es.mananta.tesoreria.api.PaginaCuotasExtra;
import es.mananta.tesoreria.api.ResumenEmision;
import es.mananta.tesoreria.api.VistaCuotaExtra;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Cuotas extraordinarias de la entidad activa (S28). */
@RestController
@RequestMapping("/api/tesoreria/extraordinarias")
@Tag(name = "Tesorería: cuotas extraordinarias", description = "Cuotas puntuales a todos, a categorías o a hermanos concretos")
class ExtraordinariasController {

    private final CuotasExtraordinariasService servicio;

    ExtraordinariasController(CuotasExtraordinariasService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Listar las cuotas extraordinarias", description = "25 por página. Con ingreso=true, las cuotas de ingreso; si no, las demás.")
    public PaginaCuotasExtra listar(@RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "false") boolean ingreso) {
        return servicio.listar(pagina, ingreso);
    }

    @GetMapping("/buscar-hermanos")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Buscar hermanos de alta para la selección", description = "Mínimo 2 letras; hasta 20.")
    public List<HermanoCuotaExtra> buscarHermanos(@RequestParam(defaultValue = "") String texto) {
        return servicio.buscarHermanos(texto);
    }

    @GetMapping("/convocatorias")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Convocatorias celebradas para cobrar por asistencia",
            description = "50 por página: título, fecha, presentes y cuántas cuotas extraordinarias las cobran ya (S49).")
    public PaginaConvocatoriasCobrables convocatorias(@RequestParam(defaultValue = "0") int pagina) {
        return servicio.convocatorias(pagina);
    }

    @GetMapping("/{id}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver una cuota extraordinaria", description = "404 si no es de la entidad activa.")
    public VistaCuotaExtra ver(@PathVariable UUID id) {
        return servicio.ver(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Crear una cuota extraordinaria (borrador)",
            description = "422 categoria_no_encontrada, hermano_no_encontrado o convocatoria_no_encontrada; 400 periodo_no_valido.")
    public VistaCuotaExtra crear(@Valid @RequestBody DatosCuotaExtra datos) {
        return servicio.crear(datos);
    }

    @PutMapping("/{id}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Editar una cuota extraordinaria",
            description = "Emitida, solo cambia la descripción (409 cuota_emitida). 409 conflicto si la versión no es la actual.")
    public VistaCuotaExtra editar(@PathVariable UUID id, @Valid @RequestBody DatosCuotaExtra datos) {
        return servicio.editar(id, datos);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar un borrador", description = "409 cuota_emitida si ya está emitida.")
    public void borrar(@PathVariable UUID id) {
        servicio.borrar(id);
    }

    @GetMapping("/{id}/vista-previa")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Vista previa de la emisión", description = "No escribe nada.")
    public ResumenEmision vistaPrevia(@PathVariable UUID id) {
        return servicio.vistaPrevia(id);
    }

    @PostMapping("/{id}/emision")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Emitir la cuota",
            description = "Idempotente: solo crea los recibos que faltan. 422 seleccion_vacia; 400 periodo_no_valido; 409 asistencia_abierta.")

    public ResumenEmision emitir(@PathVariable UUID id) {
        return servicio.emitir(id);
    }

    @DeleteMapping("/{id}/emision")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Retirar la emisión",
            description = "Borra los recibos y vuelve a borrador. 409 recibos_con_movimientos si alguno ya no está pendiente.")
    public void retirar(@PathVariable UUID id) {
        servicio.retirar(id);
    }

    @PostMapping("/{id}/hermanos")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Añadir hermanos a una cuota emitida", description = "422 hermano_no_encontrado.")
    public ResumenEmision anadir(@PathVariable UUID id, @Valid @RequestBody DatosHermanosCuotaExtra datos) {
        return servicio.anadir(id, datos.hermanos());
    }

    @PostMapping("/{id}/asistentes")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Añadir los presentes que faltan",
            description = "Solo en cuotas por asistencia emitidas (S49). 409 asistencia_abierta si la lista sigue abierta.")
    public ResumenEmision anadirFaltantes(@PathVariable UUID id) {
        return servicio.anadirFaltantes(id);
    }

    @DeleteMapping("/{id}/hermanos/{hermanoId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Quitar a un hermano de una cuota emitida",
            description = "Borra sus recibos si siguen pendientes (409 recibos_con_movimientos).")
    public void quitar(@PathVariable UUID id, @PathVariable UUID hermanoId) {
        servicio.quitar(id, hermanoId);
    }
}

package es.mananta.tesoreria;

import java.util.UUID;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.tesoreria.api.CuotaHermano;
import es.mananta.tesoreria.api.CuotasVista;
import es.mananta.tesoreria.api.DatosConfiguracionCuota;
import es.mananta.tesoreria.api.DatosCuotaIngreso;
import es.mananta.tesoreria.api.DatosFraccionamientoHermano;
import es.mananta.tesoreria.api.DatosGeneracion;
import es.mananta.tesoreria.api.DatosImportes;
import es.mananta.tesoreria.api.PaginaRecibos;
import es.mananta.tesoreria.api.ResumenGeneracion;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Cuotas ordinarias y recibos de la entidad activa (S27). */
@RestController
@RequestMapping("/api/tesoreria")
@Tag(name = "Tesorería: cuotas y recibos", description = "Cuota anual, fraccionamiento y generación de recibos")
class TesoreriaController {

    private final CuotaService cuotas;
    private final GeneracionRecibosService generacion;
    private final RecibosService recibos;

    TesoreriaController(CuotaService cuotas, GeneracionRecibosService generacion, RecibosService recibos) {
        this.cuotas = cuotas;
        this.generacion = generacion;
        this.recibos = recibos;
    }

    @GetMapping("/cuotas")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver las cuotas de un ejercicio",
            description = "Sin ejercicio, el actual. 400 periodo_no_valido si no es el actual, el anterior o el siguiente.")
    public CuotasVista ver(@RequestParam(required = false) Integer ejercicio) {
        return cuotas.ver(ejercicio);
    }

    @PutMapping("/cuotas")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Fraccionamiento por defecto y prorrateo de altas")
    public CuotasVista configurar(@Valid @RequestBody DatosConfiguracionCuota datos) {
        return cuotas.configurar(datos);
    }

    @PutMapping("/cuotas/ingreso")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cuota de ingreso y duración máxima de los plazos",
            description = "422 si falta el importe estando activa o si los plazos pasan de la duración máxima (12–60 meses).")
    public CuotasVista configurarIngreso(@Valid @RequestBody DatosCuotaIngreso datos) {
        return cuotas.configurarIngreso(datos);
    }

    @PutMapping("/cuotas/{ejercicio}/importes")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Poner las cuotas anuales de un ejercicio",
            description = "422 categoria_no_encontrada si alguna categoría no es de la entidad.")
    public CuotasVista guardarImportes(@PathVariable int ejercicio, @Valid @RequestBody DatosImportes datos) {
        return cuotas.guardarImportes(ejercicio, datos);
    }

    @PostMapping("/cuotas/{ejercicio}/importes/copiar-anterior")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Copiar las cuotas del ejercicio anterior", description = "422 sin_importes_anteriores.")
    public CuotasVista copiar(@PathVariable int ejercicio) {
        return cuotas.copiarDelAnterior(ejercicio);
    }

    @GetMapping("/hermanos/{id}/cuota")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Cuota y recibos de un hermano", description = "404 si no es de la entidad activa.")
    public CuotaHermano cuotaDeHermano(@PathVariable UUID id) {
        return cuotas.deHermano(id);
    }

    @PutMapping("/hermanos/{id}/fraccionamiento")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Fraccionamiento propio de un hermano",
            description = "Con null vuelve al de la entidad. Si ya tiene recibos este ejercicio, vale desde el siguiente.")
    public CuotaHermano fraccionamientoDeHermano(@PathVariable UUID id,
            @RequestBody DatosFraccionamientoHermano datos) {
        return cuotas.cambiarFraccionamiento(id, datos.fraccionamiento());
    }

    @GetMapping("/recibos/generacion")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Vista previa de una generación", description = "No escribe nada.")
    public ResumenGeneracion vistaPrevia(@RequestParam(required = false) Integer ejercicio,
            @RequestParam Integer hastaMes) {
        return generacion.vistaPrevia(ejercicio, hastaMes);
    }

    @PostMapping("/recibos/generacion")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Generar los recibos hasta un mes",
            description = "Idempotente: solo crea los plazos que faltan. 422 importes_incompletos.")
    public ResumenGeneracion generar(@Valid @RequestBody DatosGeneracion datos) {
        return generacion.generar(datos.ejercicio(), datos.hastaMes());
    }

    @DeleteMapping("/recibos/generacion/ultima")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Deshacer la última generación",
            description = "404 si no hay ninguna; 409 recibos_con_movimientos si alguno ya no está pendiente.")
    public ResumenGeneracion deshacer() {
        return generacion.deshacerUltima();
    }

    @GetMapping("/recibos")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Listar recibos", description = "50 por página. Sin ejercicio, el actual.")
    public PaginaRecibos listar(@RequestParam(required = false) Integer ejercicio,
            @RequestParam(required = false) Integer mes, @RequestParam(required = false) String texto,
            @RequestParam(required = false) String tipo, @RequestParam(required = false) UUID extraordinaria,
            @RequestParam(required = false) String estado, @RequestParam(defaultValue = "0") int pagina) {
        return recibos.listar(extraordinaria != null && ejercicio == null ? null : cuotas.ejercicioValido(ejercicio), mes, texto, tipo, extraordinaria, estado, pagina);
    }
}

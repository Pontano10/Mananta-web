package es.mananta.censo;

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

import es.mananta.acceso.api.AccesoHermano;
import es.mananta.acceso.api.InvitacionResumen;
import es.mananta.censo.api.DatosBaja;
import es.mananta.censo.api.DatosCancelacionMandato;
import es.mananta.censo.api.DatosMandato;
import es.mananta.censo.api.MandatoVista;
import es.mananta.censo.api.DatosHermano;
import es.mananta.censo.api.DatosPeriodo;
import es.mananta.censo.api.DatosReingreso;
import es.mananta.censo.api.FiltroEstado;
import es.mananta.censo.api.OrdenCenso;
import es.mananta.censo.api.PeriodoHermano;
import es.mananta.censo.api.FichaHermano;
import es.mananta.censo.api.PaginaHermanos;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Fichas de hermano de la entidad activa (S15). */
@RestController
@RequestMapping("/api/censo/hermanos")
@Tag(name = "Censo: hermanos", description = "Fichas del censo de la entidad activa")
class HermanosController {

    private final HermanoService hermanos;
    private final AltasBajasService altasBajas;
    private final MandatosService mandatos;

    HermanosController(HermanoService hermanos, AltasBajasService altasBajas, MandatosService mandatos) {
        this.hermanos = hermanos;
        this.altasBajas = altasBajas;
        this.mandatos = mandatos;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver el censo",
            description = "De 50 en 50, filtrado por estado (todos si no se indica) y ordenado por número, apellidos "
                    + "o antigüedad, y por categoría de cuota si se indica. «buscar» admite un DNI o NIE completo, un número o "
                    + "parte del nombre.")
    public PaginaHermanos listar(@RequestParam(required = false) @Size(max = 100) String buscar,
            @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "TODOS") FiltroEstado estado,
            @RequestParam(defaultValue = "NUMERO") OrdenCenso orden,
            @RequestParam(required = false) UUID categoria) {
        return hermanos.listar(buscar, pagina, estado, orden, categoria);
    }

    @GetMapping("/siguiente-numero")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Siguiente número libre", description = "El mayor número de la entidad más uno.")
    public SiguienteNumero siguienteNumero() {
        return new SiguienteNumero(hermanos.siguienteNumero());
    }

    @GetMapping("/{id}")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver una ficha",
            description = "Con el IBAN enmascarado y el acceso vinculado. Queda en la auditoría. 404 si no es de la entidad.")
    public FichaHermano ver(@PathVariable UUID id) {
        return hermanos.ficha(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Dar de alta una ficha",
            description = "Sin número, toma el siguiente libre. 409 numero_duplicado o dni_duplicado.")
    public FichaHermano crear(@Valid @RequestBody DatosHermano datos) {
        return hermanos.crear(datos);
    }

    @PutMapping("/{id}")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar una ficha",
            description = "El IBAN solo cambia si se envía uno nuevo o quitarIban. 409 numero_duplicado o dni_duplicado.")
    public FichaHermano cambiar(@PathVariable UUID id, @Valid @RequestBody DatosHermano datos) {
        return hermanos.actualizar(id, datos);
    }

    @PostMapping("/{id}/acceso")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Dar acceso a la aplicación",
            description = "Invita al correo de la ficha («Hermano» si no se indican perfiles). Exige además "
                    + "ACCESOS:EDITAR. 409 ficha_ya_vinculada, invitacion_duplicada o ya_tiene_acceso.")
    public InvitacionResumen darAcceso(@PathVariable UUID id, @Valid @RequestBody(required = false) Perfiles cuerpo) {
        return hermanos.darAcceso(id, cuerpo == null ? null : cuerpo.perfiles());
    }

    @PutMapping("/{id}/acceso")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Vincular con una persona que ya tiene acceso",
            description = "Exige además ACCESOS:EDITAR. 404 si la persona no es de la entidad; 409 ficha_ya_vinculada.")
    public AccesoHermano vincular(@PathVariable UUID id, @Valid @RequestBody Vinculo cuerpo) {
        return hermanos.vincular(id, cuerpo.membresiaId());
    }

    @DeleteMapping("/{id}/acceso")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Desvincular el acceso",
            description = "La persona conserva su acceso y sus perfiles. Exige además ACCESOS:EDITAR.")
    public void desvincular(@PathVariable UUID id) {
        hermanos.desvincular(id);
    }

    // --- Altas, bajas y antigüedad (S16) ----------------------------------------------------------

    @GetMapping("/{id}/periodos")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver el historial de altas y bajas", description = "Del periodo más antiguo al más reciente.")
    public List<PeriodoHermano> periodos(@PathVariable UUID id) {
        return altasBajas.periodos(id);
    }

    @PostMapping("/{id}/baja")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Dar de baja",
            description = "Cierra el periodo en curso, retira el acceso vinculado y anula sus invitaciones. "
                    + "409 ya_de_baja; 422 si la fecha es futura o anterior al alta.")
    public FichaHermano darDeBaja(@PathVariable UUID id, @Valid @RequestBody DatosBaja datos) {
        altasBajas.darDeBaja(id, datos);
        return hermanos.fichaTrasCambio(id);
    }

    @PostMapping("/{id}/reingreso")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Reingreso",
            description = "Abre un periodo nuevo con el mismo número. 409 ya_activo o reingreso_no_permitido "
                    + "(fallecimiento); 422 si la fecha no es posterior a la baja.")
    public FichaHermano reingresar(@PathVariable UUID id, @Valid @RequestBody(required = false) DatosReingreso datos) {
        altasBajas.reingresar(id, datos == null ? new DatosReingreso(null) : datos);
        return hermanos.fichaTrasCambio(id);
    }

    @PostMapping("/{id}/periodos")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Añadir un periodo antiguo", description = "Cerrado, sin solapes con los demás. 422 si no cuadra.")
    public FichaHermano anadirPeriodo(@PathVariable UUID id, @Valid @RequestBody DatosPeriodo datos) {
        altasBajas.anadirPeriodo(id, datos);
        return hermanos.fichaTrasCambio(id);
    }

    @PutMapping("/{id}/periodos/{periodoId}")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Corregir un periodo",
            description = "El periodo en curso sigue abierto y uno cerrado sigue cerrado. 422 si no cuadra.")
    public FichaHermano corregirPeriodo(@PathVariable UUID id, @PathVariable UUID periodoId,
            @Valid @RequestBody DatosPeriodo datos) {
        altasBajas.corregirPeriodo(id, periodoId, datos);
        return hermanos.fichaTrasCambio(id);
    }

    @DeleteMapping("/{id}/periodos/{periodoId}")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar un periodo antiguo", description = "Solo cerrados; siempre queda al menos uno.")
    public FichaHermano borrarPeriodo(@PathVariable UUID id, @PathVariable UUID periodoId) {
        altasBajas.borrarPeriodo(id, periodoId);
        return hermanos.fichaTrasCambio(id);
    }

    // --- Mandatos SEPA (S17) -----------------------------------------------------------------------

    @GetMapping("/{id}/mandatos")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver los mandatos SEPA", description = "El vigente y los anteriores, del más reciente al más antiguo.")
    public List<MandatoVista> mandatos(@PathVariable UUID id) {
        return mandatos.listar(id);
    }

    @GetMapping("/{id}/mandatos/referencia-sugerida")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Referencia de mandato propuesta", description = "Libre en la entidad, p. ej. H000123-01.")
    public ReferenciaSugerida referenciaSugerida(@PathVariable UUID id) {
        return new ReferenciaSugerida(mandatos.referenciaSugerida(id));
    }

    @PostMapping("/{id}/mandatos")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Registrar un mandato SEPA",
            description = "Esquema CORE. Exige ficha de alta y con IBAN (422). 409 mandato_vigente_existe o referencia_duplicada.")
    public MandatoVista crearMandato(@PathVariable UUID id, @Valid @RequestBody DatosMandato datos) {
        return mandatos.crear(id, datos);
    }

    @PutMapping("/{id}/mandatos/{mandatoId}")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Corregir un mandato",
            description = "Solo vigente y sin cobros (409 conflicto). 409 referencia_duplicada.")
    public MandatoVista corregirMandato(@PathVariable UUID id, @PathVariable UUID mandatoId,
            @Valid @RequestBody DatosMandato datos) {
        return mandatos.corregir(id, mandatoId, datos);
    }

    @PostMapping("/{id}/mandatos/{mandatoId}/cancelacion")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cancelar un mandato", description = "Con motivo. 409 conflicto si ya no está vigente.")
    public MandatoVista cancelarMandato(@PathVariable UUID id, @PathVariable UUID mandatoId,
            @Valid @RequestBody DatosCancelacionMandato datos) {
        return mandatos.cancelar(id, mandatoId, datos);
    }

    record SiguienteNumero(int numero) {
    }

    record ReferenciaSugerida(String referencia) {
    }

    record Perfiles(@Size(max = 20) List<@NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{0,39}$") String> perfiles) {
    }

    record Vinculo(@NotNull UUID membresiaId) {
    }
}

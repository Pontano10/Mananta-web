package es.mananta.plataforma;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.SoloSuperAdmin;
import es.mananta.suscripcion.PlanesService;
import es.mananta.suscripcion.SuscripcionService;
import es.mananta.suscripcion.api.CambioPlan;
import es.mananta.suscripcion.api.ConfiguracionSuscripcion;
import es.mananta.suscripcion.api.FormularioPlan;
import es.mananta.suscripcion.api.PlanVista;
import es.mananta.suscripcion.api.ResumenSuscripciones;
import es.mananta.suscripcion.api.SuscripcionEntidad;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Planes de Mananta, periodo de prueba y suscripción de cada entidad, para el SuperAdmin (S38). */
@RestController
@SoloSuperAdmin
@Tag(name = "Plataforma: planes y suscripción", description = "Solo SuperAdmin")
class PlanesPlataformaController {

    private static final String PLANES = "/api/plataforma/planes";

    private final PlanesService planes;
    private final SuscripcionService suscripciones;

    PlanesPlataformaController(PlanesService planes, SuscripcionService suscripciones) {
        this.planes = planes;
        this.suscripciones = suscripciones;
    }

    @GetMapping(PLANES)
    @Operation(summary = "Listar los planes", description = "Con sus tramos y cuántas entidades tiene cada uno.")
    public List<PlanVista> listar() {
        return planes.listar();
    }

    @PostMapping(PLANES)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crear un plan")
    public PlanVista crear(@Valid @RequestBody FormularioPlan formulario) {
        return planes.crear(formulario);
    }

    @PutMapping(PLANES + "/{id}")
    @Operation(summary = "Modificar un plan", description = "La cuota de las entidades se calcula con los tramos nuevos.")
    public PlanVista modificar(@PathVariable UUID id, @Valid @RequestBody FormularioPlan formulario) {
        return planes.modificar(id, formulario);
    }

    @DeleteMapping(PLANES + "/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Borrar un plan", description = "Solo si ninguna entidad lo tiene y no es el de por defecto.")
    public void borrar(@PathVariable UUID id) {
        planes.borrar(id);
    }

    @GetMapping("/api/plataforma/suscripcion/configuracion")
    @Operation(summary = "Ver los días de prueba y el plan por defecto")
    public ConfiguracionSuscripcion configuracion() {
        return planes.configuracion();
    }

    @PutMapping("/api/plataforma/suscripcion/configuracion")
    @Operation(summary = "Cambiar los días de prueba y el plan por defecto", description = "Vale para las altas nuevas.")
    public ConfiguracionSuscripcion configurar(@Valid @RequestBody ConfiguracionSuscripcion configuracion) {
        return planes.configurar(configuracion);
    }

    @GetMapping("/api/plataforma/suscripciones")
    @Operation(summary = "Resumen de la suscripción de todas las entidades",
            description = "Plan, hermanos activos y cuota de hoy de cada una, y el total mensual previsto.")
    public ResumenSuscripciones resumen() {
        return suscripciones.resumen();
    }

    @GetMapping("/api/plataforma/entidades/{id}/suscripcion")
    @Operation(summary = "Ver la suscripción de una entidad")
    public SuscripcionEntidad suscripcion(@PathVariable UUID id) {
        return suscripciones.de(id);
    }

    @PutMapping("/api/plataforma/entidades/{id}/suscripcion")
    @Operation(summary = "Cambiar el plan de una entidad", description = "Sin plan, la cuota no se calcula.")
    public SuscripcionEntidad cambiarPlan(@PathVariable UUID id, @RequestBody CambioPlan cambio) {
        suscripciones.cambiarPlan(id, cambio.planId());
        return suscripciones.de(id);
    }
}

package es.mananta.suscripcion;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.suscripcion.api.SuscripcionEntidad;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** La suscripción de la entidad activa, de solo lectura, para su configuración (S38). */
@RestController
@Tag(name = "Suscripción de la entidad")
class SuscripcionController {

    private final SuscripcionService suscripciones;

    SuscripcionController(SuscripcionService suscripciones) {
        this.suscripciones = suscripciones;
    }

    @GetMapping("/api/entidad/suscripcion")
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver la suscripción", description = "Estado, prueba, plan, hermanos activos y cuota mensual.")
    public SuscripcionEntidad ver() {
        return suscripciones.deLaEntidadActiva();
    }
}

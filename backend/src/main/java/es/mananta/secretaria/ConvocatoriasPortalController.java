package es.mananta.secretaria;

import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.SoloSesion;
import es.mananta.secretaria.api.ConvocatoriaPortal;
import es.mananta.secretaria.api.ConvocatoriasPortal;
import es.mananta.secretaria.api.DatosConfirmacion;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Mis convocatorias en el portal (S24). */
@RestController
@RequestMapping("/api/portal/convocatorias")
@SoloSesion(motivo = "Portal: cada persona ve solo las convocatorias en las que está convocada, según la sesión")
@Tag(name = "Portal del hermano")
class ConvocatoriasPortalController {

    private final ConvocatoriasPortalService portal;

    ConvocatoriasPortalController(ConvocatoriasPortalService portal) {
        this.portal = portal;
    }

    @GetMapping
    @Operation(summary = "Mis convocatorias", description = "Próximas y las 20 últimas pasadas.")
    public ConvocatoriasPortal mias() {
        return portal.mias();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Una de mis convocatorias", description = "Con el orden del día. 404 si no estoy convocado.")
    public ConvocatoriaPortal ver(@PathVariable UUID id) {
        return portal.detalle(id);
    }

    @PutMapping("/{id}/confirmacion")
    @Operation(summary = "Confirmar asistencia", description = "Hasta la hora de la reunión; 409 después o si se canceló.")
    public ConvocatoriaPortal confirmar(@PathVariable UUID id, @Valid @RequestBody DatosConfirmacion datos) {
        return portal.confirmar(id, datos.confirmacion());
    }
}

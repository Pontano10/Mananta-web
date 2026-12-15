package es.mananta.censo;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.censo.api.Renumeracion;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** Renumeración del censo por antigüedad (S16): vista previa y confirmación. */
@RestController
@RequestMapping("/api/censo/renumeracion")
@Tag(name = "Censo: renumeración", description = "Renumerar el censo por antigüedad")
class RenumeracionController {

    private final AltasBajasService altasBajas;

    RenumeracionController(AltasBajasService altasBajas) {
        this.altasBajas = altasBajas;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Vista previa",
            description = "Activos de 1 a N por antigüedad y los de baja a continuación. Solo lista los que cambian.")
    public Renumeracion propuesta() {
        return altasBajas.propuesta();
    }

    @PostMapping
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Confirmar la renumeración",
            description = "Con la huella de la vista previa. 409 renumeracion_desactualizada si el censo cambió.")
    public Renumeracion renumerar(@Valid @RequestBody Confirmacion confirmacion) {
        return altasBajas.renumerar(confirmacion.huella());
    }

    record Confirmacion(@NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String huella) {
    }
}

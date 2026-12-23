package es.mananta.tesoreria;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.tesoreria.api.AltaSinIngreso;
import es.mananta.tesoreria.api.DatosCobroIngreso;
import es.mananta.tesoreria.api.IngresoHermano;
import es.mananta.tesoreria.api.ResumenEmision;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Cuota de ingreso de los hermanos de la entidad activa (S50). Se configura en {@code PUT /api/tesoreria/cuotas/ingreso}. */
@RestController
@RequestMapping("/api/tesoreria/cuota-ingreso")
@Tag(name = "Tesorería: cuota de ingreso", description = "Cuota especial que se cobra al hermano que ingresa")
class CuotaIngresoController {

    private final CuotaIngresoService ingreso;
    private final CuotasExtraordinariasService extraordinarias;

    CuotaIngresoController(CuotaIngresoService ingreso, CuotasExtraordinariasService extraordinarias) {
        this.ingreso = ingreso;
        this.extraordinarias = extraordinarias;
    }

    @GetMapping("/altas-sin-cuota")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Altas recientes sin cuota de ingreso",
            description = "De los últimos 90 días; vacío si la entidad no tiene activada la cuota de ingreso.")
    public List<AltaSinIngreso> altasSinCuota() {
        return ingreso.altasSinCuota();
    }

    @GetMapping("/hermanos/{id}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Cuota de ingreso de un hermano", description = "Lo ya cobrado y la fecha propuesta. 404 si no es de la entidad.")
    public IngresoHermano deHermano(@PathVariable UUID id) {
        return ingreso.deHermano(id);
    }

    @PostMapping("/hermanos/{id}")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cobrar la cuota de ingreso a un hermano",
            description = "Emite sus recibos. 409 ingreso_ya_cobrado si «previas» no coincide con las que tiene; "
                    + "409 ya_de_baja; 400 periodo_no_valido; 422 si los plazos pasan de la duración máxima.")
    public ResumenEmision cobrar(@PathVariable UUID id, @Valid @RequestBody DatosCobroIngreso datos) {
        return extraordinarias.cobrarIngreso(id, datos);
    }
}

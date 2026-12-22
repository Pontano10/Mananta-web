package es.mananta.plataforma;

import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.SoloSuperAdmin;
import es.mananta.suscripcion.ImpagosService;
import es.mananta.suscripcion.api.ConfiguracionImpagos;
import es.mananta.suscripcion.api.DatosMotivo;
import es.mananta.suscripcion.api.ImpagoEntidad;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Impagos de las entidades con la cuota de Mananta, para el SuperAdmin (S40). */
@RestController
@SoloSuperAdmin
@Tag(name = "Plataforma: impagos", description = "Solo SuperAdmin")
class ImpagosPlataformaController {

    private static final String IMPAGOS = "/api/plataforma/impagos";

    private final ImpagosService impagos;

    ImpagosPlataformaController(ImpagosService impagos) {
        this.impagos = impagos;
    }

    @GetMapping(IMPAGOS + "/configuracion")
    @Operation(summary = "Ver los días de gracia y de aviso")
    public ConfiguracionImpagos configuracion() {
        return impagos.configuracion();
    }

    @PutMapping(IMPAGOS + "/configuracion")
    @Operation(summary = "Cambiar los días de gracia y de aviso", description = "Vale también para los impagos abiertos.")
    public ConfiguracionImpagos configurar(@Valid @RequestBody ConfiguracionImpagos configuracion) {
        return impagos.configurar(configuracion);
    }

    @GetMapping(IMPAGOS)
    @Operation(summary = "Listar los impagos abiertos", description = "Del más antiguo al más reciente.")
    public List<ImpagoEntidad> abiertos() {
        return impagos.abiertos();
    }

    @PostMapping(IMPAGOS + "/{id}/suspension")
    @Operation(summary = "Suspender la entidad", description = "Nadie puede entrar; se reactiva sola al pagar.")
    public ImpagoEntidad suspender(@PathVariable UUID id, @Valid @RequestBody DatosMotivo datos) {
        return impagos.suspender(id, datos.motivo());
    }
}

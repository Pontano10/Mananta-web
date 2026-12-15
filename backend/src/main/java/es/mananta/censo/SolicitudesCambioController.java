package es.mananta.censo;

import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.censo.api.EstadoSolicitud;
import es.mananta.censo.api.PaginaSolicitudes;
import es.mananta.censo.api.SolicitudDetalle;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Solicitudes de cambio de datos que envían los hermanos desde el portal (S20). */
@RestController
@RequestMapping("/api/censo/solicitudes")
@Tag(name = "Censo: solicitudes de cambio", description = "Cambios de datos pedidos por los hermanos")
class SolicitudesCambioController {

    private final SolicitudCambioService solicitudes;

    SolicitudesCambioController(SolicitudCambioService solicitudes) {
        this.solicitudes = solicitudes;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver las solicitudes",
            description = "De 50 en 50; de un estado (las pendientes por orden de llegada) o todas, de la más reciente.")
    public PaginaSolicitudes listar(@RequestParam(required = false) EstadoSolicitud estado,
            @RequestParam(defaultValue = "0") int pagina) {
        return solicitudes.listar(estado, pagina);
    }

    @GetMapping("/pendientes")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    @Operation(summary = "Cuántas hay pendientes")
    public Pendientes pendientes() {
        return new Pendientes(solicitudes.pendientes());
    }

    @GetMapping("/{id}")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver una solicitud", description = "Con el valor actual y el propuesto de cada campo.")
    public SolicitudDetalle ver(@PathVariable UUID id) {
        return solicitudes.detalle(id);
    }

    @PostMapping("/{id}/aplicar")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Aplicar una solicitud",
            description = "Vuelca los cambios a la ficha y avisa al hermano. 409 solicitud_resuelta o ya_de_baja.")
    public SolicitudDetalle aplicar(@PathVariable UUID id) {
        return solicitudes.aplicar(id);
    }

    @PostMapping("/{id}/rechazar")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Rechazar una solicitud",
            description = "Con motivo, que se envía al hermano. 409 solicitud_resuelta.")
    public SolicitudDetalle rechazar(@PathVariable UUID id, @Valid @RequestBody Rechazo cuerpo) {
        return solicitudes.rechazar(id, cuerpo.motivo());
    }

    record Pendientes(long pendientes) {
    }

    record Rechazo(@NotBlank @Size(max = 500) @Pattern(regexp = "[^\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]*") String motivo) {
    }
}

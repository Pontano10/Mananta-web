package es.mananta.reservas;

import java.util.Map;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.reservas.api.DatosResolucionReserva;
import es.mananta.reservas.api.EstadoReserva;
import es.mananta.reservas.api.PaginaReservas;
import es.mananta.reservas.api.ReservaVista;
import es.mananta.reservas.api.ResultadoCancelacion;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Solicitudes de reserva para quien gestiona Reservas (S37). Con el módulo apagado, todo da 404. */
@RestController
@RequestMapping("/api/reservas/solicitudes")
@Tag(name = "Reservas: solicitudes", description = "Aprobar, rechazar y cancelar reservas de espacios")
class SolicitudesReservaController {

    private final ReservasService reservas;

    SolicitudesReservaController(ReservasService reservas) {
        this.reservas = reservas;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.VER)
    @Operation(summary = "Reservas", description = "Por estado (todas si no se indica); pendientes primero; 50 por página.")
    public PaginaReservas listar(@RequestParam(required = false) EstadoReserva estado,
            @RequestParam(defaultValue = "false") boolean reciboPorRevisar,
            @RequestParam(defaultValue = "0") int pagina) {
        return reservas.listar(estado, reciboPorRevisar, pagina);
    }

    @GetMapping("/pendientes")
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.VER)
    @Operation(summary = "Cuántas solicitudes hay pendientes")
    public Map<String, Long> pendientes() {
        return Map.of("pendientes", reservas.pendientes());
    }

    @GetMapping("/{id}")
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.VER)
    @Operation(summary = "Una reserva", description = "404 si no existe o es de otra entidad.")
    public ReservaVista detalle(@PathVariable UUID id) {
        return reservas.detalle(id);
    }

    @PostMapping("/{id}/aprobar")
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Aprobar una solicitud",
            description = "Recibo si tiene importe (salvo sinCoste), evento «ocupado» y correo. "
                    + "409 ocupado, conflicto, solicitud_resuelta o reserva_no_aprobable (fecha pasada, espacio "
                    + "archivado o hermano de baja).")
    public ReservaVista aprobar(@PathVariable UUID id, @Valid @RequestBody DatosResolucionReserva datos) {
        return reservas.aprobar(id, datos);
    }

    @PostMapping("/{id}/rechazar")
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Rechazar una solicitud", description = "Con motivo, que se envía al hermano.")
    public ReservaVista rechazar(@PathVariable UUID id, @Valid @RequestBody DatosResolucionReserva datos) {
        return reservas.rechazar(id, datos);
    }

    @PostMapping("/{id}/cancelar")
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cancelar una reserva aprobada",
            description = "Con motivo. Retira el evento y anula el recibo si no tiene cobros ni está en remesa.")
    public ResultadoCancelacion cancelar(@PathVariable UUID id, @Valid @RequestBody DatosResolucionReserva datos) {
        return reservas.cancelar(id, datos);
    }

    @PostMapping("/{id}/recibo-revisado")
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Marcar revisado el recibo de una reserva cancelada",
            description = "Quita la marca «recibo por revisar». Repetirlo no cambia nada.")
    public ReservaVista reciboRevisado(@PathVariable UUID id) {
        return reservas.marcarReciboRevisado(id);
    }
}

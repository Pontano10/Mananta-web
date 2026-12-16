package es.mananta.calendario;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.calendario.api.EventoVista;
import es.mananta.comun.seguridad.SoloSesion;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Calendario en el portal del hermano (S22). No depende de la matriz: cada persona ve los eventos para
 * todos y, si tiene cargo en la entidad activa, también los «solo cargos». Todo sale de la sesión.
 */
@RestController
@RequestMapping("/api/portal/calendario")
@SoloSesion(motivo = "Portal: cada persona ve los eventos que le corresponden según la membresía de la sesión")
@Tag(name = "Portal del hermano")
class CalendarioPortalController {

    private final CalendarioPortalService calendario;

    CalendarioPortalController(CalendarioPortalService calendario) {
        this.calendario = calendario;
    }

    @GetMapping
    @Operation(summary = "Mis eventos de un rango de días", description = "Como mucho 100 días. 422 si el rango no vale.")
    public List<EventoVista> listar(@RequestParam(required = false) LocalDate desde,
            @RequestParam(required = false) LocalDate hasta) {
        return calendario.enRango(desde, hasta);
    }

    @GetMapping("/proximos")
    @Operation(summary = "Mis próximos eventos", description = "Los 3 siguientes que no están cancelados.")
    public List<EventoVista> proximos() {
        return calendario.proximos();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Ver un evento", description = "404 si no existe o no me corresponde.")
    public EventoVista ver(@PathVariable UUID id) {
        return calendario.detalle(id);
    }
}

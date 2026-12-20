package es.mananta.reservas;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.SoloSesion;
import es.mananta.reservas.api.DatosSolicitudReserva;
import es.mananta.reservas.api.EspacioVista;
import es.mananta.reservas.api.ReservaVista;
import es.mananta.reservas.api.TramoOcupado;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Reservas en el portal del hermano (S37). Va bajo {@code /api/reservas} para que el módulo apagado dé 404 también
 * aquí. No depende de la matriz de permisos: el hermano sale de la ficha vinculada a la sesión.
 */
@RestController
@RequestMapping("/api/reservas/portal")
@SoloSesion(motivo = "Portal: el hermano pide y ve solo sus reservas, según la ficha de la sesión")
@Tag(name = "Portal del hermano")
class ReservasPortalController {

    private final ReservasService reservas;

    ReservasPortalController(ReservasService reservas) {
        this.reservas = reservas;
    }

    @GetMapping("/espacios")
    @Operation(summary = "Espacios que se pueden pedir", description = "Con franjas, costes y normas. 404 sin_ficha.")
    public List<EspacioVista> espacios() {
        return reservas.espaciosDelPortal();
    }

    @GetMapping("/espacios/{id}/ocupacion")
    @Operation(summary = "Tramos ocupados de un espacio", description = "Sin decir de quién; como mucho 62 días.")
    public List<TramoOcupado> ocupacion(@PathVariable UUID id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return reservas.ocupacion(id, desde, hasta);
    }

    @GetMapping("/mias")
    @Operation(summary = "Mis reservas", description = "Las de mi ficha, las más recientes primero.")
    public List<ReservaVista> mias() {
        return reservas.mias();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Pedir una reserva",
            description = "El importe lo calcula el servidor. 409 ocupado o limite_alcanzado (5 pendientes); 422.")
    public ReservaVista solicitar(@Valid @RequestBody DatosSolicitudReserva datos) {
        return reservas.solicitar(datos);
    }

    @PostMapping("/{id}/cancelar")
    @Operation(summary = "Cancelar una solicitud mía pendiente", description = "404 si no es mía; 409 si ya se resolvió.")
    public ReservaVista cancelar(@PathVariable UUID id) {
        return reservas.cancelarMia(id);
    }
}

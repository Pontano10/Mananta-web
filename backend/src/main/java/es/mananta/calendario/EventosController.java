package es.mananta.calendario;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.calendario.api.DatosEvento;
import es.mananta.calendario.api.EventoVista;
import es.mananta.calendario.api.TipoActoResumen;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Gestión del calendario (S22). Leer exige {@code CALENDARIO:VER}; crear y cambiar, {@code EDITAR}. */
@RestController
@RequestMapping("/api/calendario")
@Tag(name = "Calendario", description = "Eventos de la entidad: crear, cambiar, cancelar y borrar")
class EventosController {

    private final EventosService eventos;

    EventosController(EventosService eventos) {
        this.eventos = eventos;
    }

    @GetMapping("/eventos")
    @RequierePermiso(modulo = Modulo.CALENDARIO, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver los eventos de un rango de días",
            description = "Todos los que se solapan con [desde, hasta], como mucho 100 días. 422 si el rango no vale.")
    public List<EventoVista> listar(@RequestParam(required = false) LocalDate desde,
            @RequestParam(required = false) LocalDate hasta) {
        return eventos.enRango(desde, hasta);
    }

    @GetMapping("/eventos/{id}")
    @RequierePermiso(modulo = Modulo.CALENDARIO, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver un evento", description = "404 si no es de la entidad.")
    public EventoVista ver(@PathVariable UUID id) {
        return eventos.detalle(id);
    }

    @PostMapping("/eventos")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.CALENDARIO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Crear un evento", description = "Fechas y horas de Madrid. 422 si algo no es válido.")
    public EventoVista crear(@Valid @RequestBody DatosEvento datos) {
        return eventos.crear(datos);
    }

    @PutMapping("/eventos/{id}")
    @RequierePermiso(modulo = Modulo.CALENDARIO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar un evento", description = "409 gestionado_por_convocatoria si lo creó una convocatoria.")
    public EventoVista cambiar(@PathVariable UUID id, @Valid @RequestBody DatosEvento datos) {
        return eventos.actualizar(id, datos);
    }

    @PostMapping("/eventos/{id}/cancelar")
    @RequierePermiso(modulo = Modulo.CALENDARIO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cancelar", description = "Sigue a la vista, marcado como cancelado. 409 estado_no_valido si ya lo está.")
    public EventoVista cancelar(@PathVariable UUID id) {
        return eventos.cancelar(id, true);
    }

    @PostMapping("/eventos/{id}/reactivar")
    @RequierePermiso(modulo = Modulo.CALENDARIO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Reactivar un evento cancelado", description = "409 estado_no_valido si no está cancelado.")
    public EventoVista reactivar(@PathVariable UUID id) {
        return eventos.cancelar(id, false);
    }

    @DeleteMapping("/eventos/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.CALENDARIO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar un evento", description = "409 gestionado_por_convocatoria si lo creó una convocatoria.")
    public void borrar(@PathVariable UUID id) {
        eventos.borrar(id);
    }

    @GetMapping("/tipos-acto")
    @RequierePermiso(modulo = Modulo.CALENDARIO, nivel = NivelPermiso.VER)
    @Operation(summary = "Actos propios para elegir el tipo de un evento")
    public List<TipoActoResumen> tiposActo() {
        return eventos.tiposActo();
    }
}

package es.mananta.reservas;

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

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.reservas.api.DatosEspacio;
import es.mananta.reservas.api.DatosFranja;
import es.mananta.reservas.api.EspacioVista;
import es.mananta.reservas.api.FranjaVista;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Espacios reservables y sus franjas (S36). Con el módulo Reservas apagado, todo da 404. */
@RestController
@RequestMapping("/api/reservas/espacios")
@Tag(name = "Reservas: espacios", description = "Espacios reservables, franjas, costes y normas de uso")
class EspaciosController {

    private final EspaciosService espacios;

    EspaciosController(EspaciosService espacios) {
        this.espacios = espacios;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.VER)
    @Operation(summary = "Espacios", description = "Por nombre. Sin archivados salvo que se pidan; sin franjas.")
    public List<EspacioVista> listar(@RequestParam(defaultValue = "false") boolean archivados) {
        return espacios.listar(archivados);
    }

    @GetMapping("/{id}")
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.VER)
    @Operation(summary = "Un espacio con sus franjas")
    public EspacioVista detalle(@PathVariable UUID id) {
        return espacios.detalle(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Dar de alta un espacio",
            description = "Con la franja «Día completo». 409 nombre_repetido o limite_alcanzado (50).")
    public EspacioVista crear(@Valid @RequestBody DatosEspacio datos) {
        return espacios.crear(datos);
    }

    @PutMapping("/{id}")
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar un espacio", description = "Con su versión. 409 conflicto o nombre_repetido.")
    public EspacioVista modificar(@PathVariable UUID id, @Valid @RequestBody DatosEspacio datos) {
        return espacios.modificar(id, datos);
    }

    @PostMapping("/{id}/archivar")
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Archivar un espacio", description = "Deja de ofrecerse; se puede recuperar.")
    public EspacioVista archivar(@PathVariable UUID id) {
        return espacios.archivar(id, true);
    }

    @PostMapping("/{id}/recuperar")
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Recuperar un espacio archivado")
    public EspacioVista recuperar(@PathVariable UUID id) {
        return espacios.archivar(id, false);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar un espacio y sus franjas")
    public void borrar(@PathVariable UUID id) {
        espacios.borrar(id);
    }

    @PostMapping("/{id}/franjas")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Añadir una franja", description = "409 nombre_repetido o limite_alcanzado (20).")
    public FranjaVista crearFranja(@PathVariable UUID id, @Valid @RequestBody DatosFranja datos) {
        return espacios.crearFranja(id, datos);
    }

    @PutMapping("/{id}/franjas/{franja}")
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar una franja", description = "Con su versión. 409 conflicto o nombre_repetido.")
    public FranjaVista modificarFranja(@PathVariable UUID id, @PathVariable UUID franja,
            @Valid @RequestBody DatosFranja datos) {
        return espacios.modificarFranja(id, franja, datos);
    }

    @DeleteMapping("/{id}/franjas/{franja}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.RESERVAS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar una franja")
    public void borrarFranja(@PathVariable UUID id, @PathVariable UUID franja) {
        espacios.borrarFranja(id, franja);
    }
}

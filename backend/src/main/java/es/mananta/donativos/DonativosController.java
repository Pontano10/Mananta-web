package es.mananta.donativos;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.donativos.api.DatosAnulacionDonativo;
import es.mananta.donativos.api.DatosDonativo;
import es.mananta.donativos.api.DonativoVista;
import es.mananta.donativos.api.PaginaDonativos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Donativos de la entidad activa (S41). Con el módulo Donativos apagado, todo da 404. */
@RestController
@RequestMapping("/api/donativos/donativos")
@Tag(name = "Donativos: registro", description = "Donativos dinerarios o en especie y su anulación")
class DonativosController {

    private final DonativosService donativos;

    DonativosController(DonativosService donativos) {
        this.donativos = donativos;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Donativos", description = "50 por página, más recientes primero; por año natural y donante.")
    public PaginaDonativos listar(@RequestParam(required = false) Integer anio,
            @RequestParam(required = false) UUID donante, @RequestParam(defaultValue = "0") int pagina) {
        return donativos.listar(anio, donante, pagina);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Registrar un donativo",
            description = "Si es dinerario, apunta el ingreso en el libro (salvo yaEnLibro). 409 ejercicio_cerrado; "
                    + "422 cuenta_no_valida si no hay cuenta para el medio.")
    public DonativoVista registrar(@Valid @RequestBody DatosDonativo datos) {
        return donativos.registrar(datos);
    }

    @PostMapping("/{id}/anular")
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Anular un donativo",
            description = "Con motivo; rectifica su apunte del libro con fecha de hoy. 409 donativo_anulado o ejercicio_cerrado.")
    public DonativoVista anular(@PathVariable UUID id, @Valid @RequestBody DatosAnulacionDonativo datos) {
        return donativos.anular(id, datos.motivo(), Boolean.TRUE.equals(datos.confirmarDeclarado()));
    }
}

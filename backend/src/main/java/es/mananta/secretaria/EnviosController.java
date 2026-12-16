package es.mananta.secretaria;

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
import es.mananta.secretaria.api.AlcanceEnvio;
import es.mananta.secretaria.api.DatosEnvio;
import es.mananta.secretaria.api.DestinatariosEnvio;
import es.mananta.secretaria.api.EnvioDetalle;
import es.mananta.secretaria.api.PaginaEnvios;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Envíos con enlace seguro (S26). Leer exige {@code SECRETARIA:VER}; todo lo demás, {@code EDITAR}. */
@RestController
@RequestMapping("/api/secretaria/envios")
@Tag(name = "Envíos", description = "Actas y documentos por correo con enlace seguro y caducidad")
class EnviosController {

    private final EnviosService envios;

    EnviosController(EnviosService envios) {
        this.envios = envios;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Registro de envíos", description = "De 50 en 50, del más reciente al más antiguo.")
    public PaginaEnvios listar(@RequestParam(defaultValue = "0") int pagina) {
        return envios.listar(pagina);
    }

    @GetMapping("/{id}")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver un envío con su registro de accesos", description = "404 si no es de la entidad.")
    public EnvioDetalle ver(@PathVariable UUID id) {
        return envios.detalle(id);
    }

    @PostMapping("/alcance")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "A cuántos hermanos llegaría una selección",
            description = "Con cuántos tienen correo y quiénes no.")
    public AlcanceEnvio alcance(@Valid @RequestBody DestinatariosEnvio destinatarios) {
        return envios.alcance(destinatarios);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Enviar actas y documentos por enlace seguro",
            description = "Un enlace y un correo por hermano. Repetir el mismo id devuelve el envío ya creado. "
                    + "422 acta_no_aprobada, 422 url_publica_no_configurada, 403 si incluye documentos sin "
                    + "permiso de Documentos, 404 si un acta o documento no es de la entidad, 429 si se pide "
                    + "demasiadas veces.")
    public EnvioDetalle crear(@Valid @RequestBody DatosEnvio datos) {
        return envios.crear(datos);
    }

    @PostMapping("/{id}/revocar")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Revocar todos los enlaces del envío", description = "409 revocado si ya lo estaba.")
    public EnvioDetalle revocar(@PathVariable UUID id) {
        return envios.revocar(id);
    }

    @PostMapping("/{id}/destinatarios/{destinatario}/revocar")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Revocar el enlace de un hermano", description = "409 revocado si ya lo estaba.")
    public EnvioDetalle revocarDestinatario(@PathVariable UUID id, @PathVariable UUID destinatario) {
        return envios.revocarDestinatario(id, destinatario);
    }

    @PostMapping("/{id}/destinatarios/{destinatario}/reenviar")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Reenviar el enlace a un hermano",
            description = "Revoca el anterior y manda uno nuevo. 422 si ya no está activo o no tiene correo.")
    public EnvioDetalle reenviar(@PathVariable UUID id, @PathVariable UUID destinatario) {
        return envios.reenviar(id, destinatario);
    }
}

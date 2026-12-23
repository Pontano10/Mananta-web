package es.mananta.censo;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.censo.api.FichaHermano;
import es.mananta.censo.api.SupresionPrevia;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Exportación y supresión de los datos de un hermano (S44, RGPD arts. 15, 17 y 20). */
@RestController
@RequestMapping("/api/censo/hermanos/{id}")
@Tag(name = "Censo: protección de datos", description = "Exportar y suprimir los datos de un hermano")
class ProteccionDatosController {

    private final ProteccionDatosService proteccion;

    ProteccionDatosController(ProteccionDatosService proteccion) {
        this.proteccion = proteccion;
    }

    @GetMapping("/datos-personales")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Exportar sus datos",
            description = "Todos sus datos en la entidad, en claro y en JSON, para entregárselos. 409 datos_suprimidos; "
                    + "10 por hora y persona. Queda auditado.")
    public ResponseEntity<byte[]> exportar(@PathVariable UUID id) {
        return descarga(proteccion.exportar(id));
    }

    @GetMapping("/supresion")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Comprobar si se pueden suprimir sus datos",
            description = "Exige además CONFIGURACION:EDITAR. Lo que lo impide y hasta cuándo se conservaría lo bloqueado.")
    public SupresionPrevia comprobar(@PathVariable UUID id) {
        return proteccion.comprobar(id);
    }

    @PostMapping("/supresion")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Suprimir sus datos",
            description = "Exige además CONFIGURACION:EDITAR y el número del hermano para confirmar. Solo de baja y sin "
                    + "nada pendiente: 409 supresion_impedida (motivos en el detalle) o datos_suprimidos; 422 si el "
                    + "número no coincide. No se puede deshacer.")
    public FichaHermano suprimir(@PathVariable UUID id, @RequestBody(required = false) Confirmacion cuerpo) {
        return proteccion.suprimir(id, cuerpo == null ? null : cuerpo.numero());
    }

    /** Número del hermano, escrito a mano para confirmar (se valida tras comprobar el permiso adicional). */
    record Confirmacion(Integer numero) {
    }

    static ResponseEntity<byte[]> descarga(ProteccionDatosService.Exportacion e) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).contentLength(e.contenido().length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(e.nombre(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(e.contenido());
    }
}

package es.mananta.entidad;

import java.nio.charset.StandardCharsets;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.comun.seguridad.SoloSesion;
import es.mananta.entidad.api.ClausulaPrivacidad;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Registro de actividades de tratamiento y cláusula informativa de la entidad activa (S44). */
@RestController
@RequestMapping("/api/entidad/privacidad")
@Tag(name = "Entidad: protección de datos", description = "Registro de actividades y cláusula informativa")
class PrivacidadController {

    private final PrivacidadEntidadService privacidad;

    PrivacidadController(PrivacidadEntidadService privacidad) {
        this.privacidad = privacidad;
    }

    @GetMapping("/clausula")
    @SoloSesion(motivo = "Información de protección de datos de la entidad, que debe poder leer cualquier miembro")
    @Operation(summary = "Datos de la cláusula informativa",
            description = "Responsable, contacto, encargado y módulos que usa la entidad (RGPD art. 13).")
    public ClausulaPrivacidad clausula() {
        return privacidad.clausula();
    }

    @GetMapping("/registro-actividades")
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.VER)
    @Operation(summary = "Registro de actividades de tratamiento en PDF",
            description = "Generado con los datos de la entidad y sus módulos activos (RGPD art. 30.1). Queda auditado.")
    public ResponseEntity<byte[]> registroActividades() {
        byte[] pdf = privacidad.registroActividades();
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).contentLength(pdf.length)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("registro-actividades-tratamiento.pdf", StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(pdf);
    }
}

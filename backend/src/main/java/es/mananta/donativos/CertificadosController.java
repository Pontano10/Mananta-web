package es.mananta.donativos;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.donativos.api.ConfiguracionDonativos;
import es.mananta.donativos.api.DatosConfiguracionDonativos;
import es.mananta.donativos.api.ResumenCertificados;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Certificado anual de donativos y su configuración (S41). Con el módulo Donativos apagado, todo da 404. */
@RestController
@RequestMapping("/api/donativos")
@Tag(name = "Donativos: certificados", description = "Certificado anual por donante (Ley 49/2002, art. 24)")
class CertificadosController {

    private static final MediaType ZIP = MediaType.parseMediaType("application/zip");

    private final CertificadosService certificados;

    CertificadosController(CertificadosService certificados) {
        this.certificados = certificados;
    }

    @GetMapping("/configuracion")
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Configuración del certificado")
    public ConfiguracionDonativos configuracion() {
        return certificados.configuracion();
    }

    @PutMapping("/configuracion")
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar la configuración del certificado", description = "Con su versión (0 la primera vez). 409 conflicto.")
    public ConfiguracionDonativos guardar(@Valid @RequestBody DatosConfiguracionDonativos datos) {
        return certificados.guardarConfiguracion(datos);
    }

    @GetMapping("/certificados")
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Donantes con donativos en un año natural", description = "Año actual si no se indica.")
    public ResumenCertificados resumen(@RequestParam(required = false) Integer anio) {
        return certificados.resumen(anio);
    }

    @GetMapping("/certificados/{anio}/donantes/{donante}")
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Certificado de un donante en PDF",
            description = "Lleva NIF y domicilio: exige EDITAR. 422 configuracion_incompleta; 10 descargas por minuto y usuario. Queda auditado.")
    public ResponseEntity<byte[]> certificado(@PathVariable int anio, @PathVariable UUID donante) {
        CertificadosService.Descarga d = certificados.certificado(anio, donante);
        return descarga(d, MediaType.APPLICATION_PDF);
    }

    @GetMapping("/certificados/{anio}/zip")
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Todos los certificados de un año en un ZIP",
            description = "Hasta 2.000 donantes; exige EDITAR. 422 configuracion_incompleta; 2 por minuto y entidad. Queda auditado.")
    public ResponseEntity<byte[]> zip(@PathVariable int anio) {
        return descarga(certificados.zip(anio), ZIP);
    }

    private static ResponseEntity<byte[]> descarga(CertificadosService.Descarga d, MediaType tipo) {
        return ResponseEntity.ok().contentType(tipo).contentLength(d.contenido().length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(d.nombre(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(d.contenido());
    }
}

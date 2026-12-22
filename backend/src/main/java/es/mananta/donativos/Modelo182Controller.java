package es.mananta.donativos;

import java.nio.charset.StandardCharsets;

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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.donativos.api.DatosFicheroModelo182;
import es.mananta.donativos.api.RevisionModelo182;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Modelo 182 (S42): revisión previa y fichero para la Sede de la AEAT. Con el módulo Donativos apagado, 404. */
@RestController
@RequestMapping("/api/donativos/modelo-182")
@Tag(name = "Donativos: modelo 182", description = "Declaración informativa de donativos recibidos")
class Modelo182Controller {

    private static final MediaType TEXTO = MediaType.parseMediaType("text/plain;charset=ISO-8859-1");

    private final Modelo182Service modelo;

    Modelo182Controller(Modelo182Service modelo) {
        this.modelo = modelo;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Revisión previa del modelo 182 de un año",
            description = "Año anterior si no se indica (desde 2024). NIF enmascarados; errores y avisos.")
    public RevisionModelo182 revision(@RequestParam(required = false) Integer anio) {
        return modelo.revision(anio);
    }

    @PostMapping("/{anio}/fichero")
    @RequierePermiso(modulo = Modulo.DONATIVOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Generar el fichero del modelo 182",
            description = "Texto ISO-8859-1 de 250 posiciones por registro. 422 modelo182_con_errores; "
                    + "10 por minuto y usuario. Queda en el historial y en la auditoría.")
    public ResponseEntity<byte[]> fichero(@PathVariable int anio, @Valid @RequestBody DatosFicheroModelo182 datos) {
        CertificadosService.Descarga d = modelo.fichero(anio, datos);
        return ResponseEntity.ok().contentType(TEXTO).contentLength(d.contenido().length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(d.nombre(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(d.contenido());
    }
}

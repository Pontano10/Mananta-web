package es.mananta.secretaria;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.ficheros.DescargaFichero;
import es.mananta.comun.seguridad.RutasPublicas;
import es.mananta.comun.seguridad.SinSesion;
import es.mananta.secretaria.api.EnlaceVista;
import es.mananta.secretaria.api.PeticionEnlace;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Páginas públicas de los enlaces de envío (S26). El token va en el cuerpo (nunca en la URL).
 * {@code 404 enlace_no_disponible} para todo enlace que no se pueda usar; {@code 429} al pasar de los límites.
 */
@RestController
@SinSesion(motivo = "Lo protege el token del enlace (256 bits, solo su hash en la base de datos), con límites por IP y por enlace")
@Tag(name = "Enlaces de envío", description = "Acceso sin sesión a lo enviado por enlace seguro")
class EnlacesPublicosController {

    private final EnlacesPublicosService enlaces;

    EnlacesPublicosController(EnlacesPublicosService enlaces) {
        this.enlaces = enlaces;
    }

    @PostMapping(RutasPublicas.ENLACE_CONSULTAR)
    @Operation(summary = "Datos de un enlace de envío", description = "Registra la consulta.")
    public ResponseEntity<EnlaceVista> consultar(@RequestBody PeticionEnlace peticion, HttpServletRequest http) {
        EnlaceVista vista = enlaces.consultar(peticion.token(), http.getRemoteAddr());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Referrer-Policy", "no-referrer")
                .body(vista);
    }

    @PostMapping(RutasPublicas.ENLACE_DESCARGAR)
    @Operation(summary = "Descargar un elemento de un enlace de envío", description = "Por su orden en el envío.")
    public ResponseEntity<InputStreamResource> descargar(@RequestBody PeticionEnlace peticion,
            HttpServletRequest http) {
        return DescargaFichero.comoAdjunto(enlaces.descargar(peticion.token(), peticion.elemento(), http.getRemoteAddr()));
    }
}

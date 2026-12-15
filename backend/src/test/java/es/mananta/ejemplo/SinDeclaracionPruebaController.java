package es.mananta.ejemplo;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Solo en pruebas: un endpoint que se ha olvidado declarar su permiso. La prueba de arquitectura no lo
 * ve (no analiza las clases de prueba), así que sirve para comprobar la segunda barrera: el interceptor
 * lo cierra con {@code 403 sin_permiso} (S14).
 */
@RestController
class SinDeclaracionPruebaController {

    static final String RUTA = "/api/pruebas/sin-declaracion";

    @GetMapping(RUTA)
    String olvidado() {
        return "no debería verse";
    }
}

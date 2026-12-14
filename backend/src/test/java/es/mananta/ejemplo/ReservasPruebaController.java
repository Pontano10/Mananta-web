package es.mananta.ejemplo;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;

/**
 * API de un módulo opcional, solo en pruebas: Reservas aún no tiene API propia (S10). Pide un permiso
 * que hoy solo tiene el Administrador, para comprobar que el {@code 404} del módulo va antes.
 */
@RestController
class ReservasPruebaController {

    @GetMapping("/api/reservas/prueba")
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.VER)
    Map<String, String> prueba() {
        return Map.of("modulo", "RESERVAS");
    }
}

package es.mananta.ejemplo;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;

/**
 * API de Tesorería, solo en pruebas: el módulo aún no tiene API propia (E6). Sirve para comprobar que la
 * matriz de permisos (S12) deja ver con {@code VER} y modificar solo con {@code EDITAR}.
 */
@RestController
class TesoreriaPruebaController {

    @GetMapping("/api/tesoreria/prueba")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    Map<String, String> ver() {
        return Map.of("modulo", "TESORERIA");
    }

    @PostMapping("/api/tesoreria/prueba")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    Map<String, String> modificar() {
        return Map.of("modulo", "TESORERIA", "hecho", "si");
    }
}

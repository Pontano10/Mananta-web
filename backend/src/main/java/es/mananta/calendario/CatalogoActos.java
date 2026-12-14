package es.mananta.calendario;

import java.util.List;

import es.mananta.entidad.api.TipoEntidad;

/**
 * Actos propios con los que empieza cada entidad según su tipo (S11). Mientras D-1 siga abierta, los dos
 * tipos reciben la misma lista genérica y cada entidad la edita. La migración V10 usa la misma lista para
 * las entidades que ya existían.
 */
final class CatalogoActos {

    private static final List<String> GENERICOS = List.of(
            "Junta ordinaria",
            "Junta extraordinaria",
            "Asamblea general",
            "Culto",
            "Salida procesional",
            "Convivencia");

    private CatalogoActos() {
    }

    static List<String> de(TipoEntidad tipo) {
        return switch (tipo) {
            case CORPORACION, COFRADIA -> GENERICOS;
        };
    }
}

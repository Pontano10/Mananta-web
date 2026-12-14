package es.mananta.acceso;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import es.mananta.acceso.api.TipoPerfil;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.entidad.api.TipoEntidad;

/**
 * Perfiles base y cargos predefinidos de cada tipo de entidad (ESPECIFICACION §3, S11). Son los valores con
 * los que empieza cada entidad: después, los cargos los crea, renombra, ordena y borra el Administrador, y
 * sus permisos llegan con la matriz de S12. El nombre del perfil de presidencia depende del tipo
 * («Presidencia» o «Cofrade Mayor»), igual que su término en los ficheros de traducción.
 */
final class CatalogoPerfiles {

    record Definicion(String codigo, String nombre, TipoPerfil tipo, boolean editable) {
    }

    private CatalogoPerfiles() {
    }

    static List<Definicion> de(TipoEntidad tipo) {
        String presidencia = tipo == TipoEntidad.COFRADIA ? "Cofrade Mayor" : "Presidencia";
        List<Definicion> base = List.of(
                new Definicion(ADMINISTRADOR, "Administrador", TipoPerfil.BASE, false),
                new Definicion("PRESIDENCIA", presidencia, TipoPerfil.BASE, false),
                new Definicion("TESORERIA", "Tesorería", TipoPerfil.BASE, false),
                new Definicion("SECRETARIA", "Secretaría", TipoPerfil.BASE, false),
                new Definicion("HERMANO", "Hermano", TipoPerfil.BASE, false));
        List<Definicion> cargos = switch (tipo) {
            case CORPORACION -> List.of(
                    cargo("VICEPRESIDENCIA_1", "Vicepresidencia 1.ª"),
                    cargo("VICEPRESIDENCIA_2", "Vicepresidencia 2.ª"),
                    cargo("ECONOMO", "Ecónomo"),
                    cargo("RESPONSABLE_FIGURAS", "Responsable de figuras"),
                    cargo("MANTENIMIENTO_CUARTEL", "Mantenimiento del cuartel"),
                    cargo("JEFE_BARRA", "Jefe de barra"),
                    cargo("PROTOCOLO", "Protocolo"),
                    cargo("VOCAL", "Vocal"));
            case COFRADIA -> List.of(
                    cargo("VICECOFRADE", "Vicecofrade"),
                    cargo("PRIOSTE", "Prioste"),
                    cargo("FISCAL", "Fiscal"),
                    cargo("HERMANO_MAYOR", "Hermano Mayor"),
                    cargo("TENIENTE_HERMANO_MAYOR", "Teniente de Hermano Mayor"),
                    cargo("MAYORDOMIA", "Mayordomía"),
                    cargo("CAMARERIA", "Camarería"),
                    cargo("VOCAL", "Vocal"));
        };
        return Stream.concat(base.stream(), cargos.stream()).toList();
    }

    private static Definicion cargo(String codigo, String nombre) {
        return new Definicion(codigo, nombre, TipoPerfil.CARGO, true);
    }

    /** Código del perfil base del Administrador. */
    static final String ADMINISTRADOR = "ADMINISTRADOR";

    /**
     * Permisos fijos de los perfiles (ADR-0004): el Administrador siempre edita Configuración y Accesos.
     * La matriz configurable de S12 se sumará a estos.
     */
    static Set<String> permisosFijos(Collection<String> codigosDePerfiles) {
        if (!codigosDePerfiles.contains(ADMINISTRADOR)) {
            return Set.of();
        }
        return Set.of(NivelPermiso.EDITAR.de(Modulo.CONFIGURACION), NivelPermiso.EDITAR.de(Modulo.ACCESOS));
    }
}

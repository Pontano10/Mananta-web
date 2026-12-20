package es.mananta.acceso;

import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import es.mananta.acceso.api.TipoPerfil;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.entidad.api.TipoEntidad;

/**
 * Perfiles base y cargos predefinidos de cada tipo de entidad (ESPECIFICACION §3, S11). Son los valores con
 * los que empieza cada entidad: después, los cargos los crea, renombra, ordena y borra el Administrador, y
 * sus permisos se ponen en la matriz (S12). El nombre del perfil de presidencia depende del tipo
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
     * Permisos fijos de un perfil (ADR-0004): el Administrador siempre edita Configuración y Accesos, para
     * que la entidad no se quede sin nadie que la gestione. En la matriz salen bloqueados.
     */
    static Map<Modulo, NivelPermiso> fijosDe(String codigo) {
        if (!ADMINISTRADOR.equals(codigo)) {
            return Map.of();
        }
        return Map.of(Modulo.CONFIGURACION, NivelPermiso.EDITAR, Modulo.ACCESOS, NivelPermiso.EDITAR);
    }

    /** Permisos fijos ({@code MODULO:NIVEL}) de una persona con estos perfiles. */
    static Set<String> permisosFijos(Collection<String> codigosDePerfiles) {
        Set<String> permisos = new HashSet<>();
        codigosDePerfiles.forEach(codigo -> fijosDe(codigo).forEach((modulo, nivel) -> permisos.add(nivel.de(modulo))));
        return Set.copyOf(permisos);
    }

    /**
     * Matriz con la que empieza cada perfil base al crear la entidad (S12; la migración V11 aplica la
     * misma a las entidades que ya existían). Cargos y perfiles personalizados empiezan sin permisos.
     */
    static Map<Modulo, NivelPermiso> permisosIniciales(String codigo) {
        Map<Modulo, NivelPermiso> permisos = new EnumMap<>(Modulo.class);
        switch (codigo) {
            case ADMINISTRADOR -> Arrays.stream(Modulo.values()).forEach(m -> permisos.put(m, NivelPermiso.EDITAR));
            case "PRESIDENCIA" -> Arrays.stream(Modulo.values()).filter(m -> m != Modulo.ACCESOS)
                    .forEach(m -> permisos.put(m, NivelPermiso.VER));
            case "TESORERIA" -> {
                poner(permisos, NivelPermiso.EDITAR, Modulo.TESORERIA, Modulo.DONATIVOS, Modulo.FACTURACION);
                poner(permisos, NivelPermiso.VER, Modulo.CENSO, Modulo.TABLON, Modulo.CALENDARIO, Modulo.DOCUMENTOS);
            }
            case "SECRETARIA" -> {
                // S37: Secretaría aprueba las reservas (decisión del responsable).
                poner(permisos, NivelPermiso.EDITAR, Modulo.CENSO, Modulo.SECRETARIA, Modulo.TABLON, Modulo.CALENDARIO,
                        Modulo.DOCUMENTOS, Modulo.RESERVAS);
            }
            default -> {
                // Hermano, cargos y personalizados: sin permisos (el portal no depende de la matriz).
            }
        }
        return permisos;
    }

    private static void poner(Map<Modulo, NivelPermiso> permisos, NivelPermiso nivel, Modulo... modulos) {
        for (Modulo modulo : modulos) {
            permisos.put(modulo, nivel);
        }
    }
}

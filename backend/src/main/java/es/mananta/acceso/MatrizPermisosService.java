package es.mananta.acceso;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.api.FilaPermisos;
import es.mananta.acceso.api.MatrizPermisos;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;

/**
 * Matriz de permisos de la entidad activa (S12, ADR-0004): perfil × módulo × {@code NINGUNO | VER | EDITAR}.
 * Los permisos efectivos se recalculan en cada petición ({@link MembresiaService#permisosEfectivos}), así
 * que un cambio se aplica a todas las sesiones de la entidad en su siguiente petición.
 */
@Service
public class MatrizPermisosService {

    private static final String RECURSO = "perfil";
    private static final String NINGUNO = "NINGUNO";

    private final PerfilRepository perfiles;
    private final PermisoPerfilRepository permisos;
    private final Auditor auditor;

    MatrizPermisosService(PerfilRepository perfiles, PermisoPerfilRepository permisos, Auditor auditor) {
        this.perfiles = perfiles;
        this.permisos = permisos;
        this.auditor = auditor;
    }

    @Transactional(readOnly = true)
    public MatrizPermisos matriz() {
        ContextoEntidad.entidadActivaObligatoria();
        Map<UUID, Map<Modulo, NivelPermiso>> porPerfil = new HashMap<>();
        for (PermisoPerfil permiso : permisos.findAll()) {
            porPerfil.computeIfAbsent(permiso.getPerfilId(), id -> new EnumMap<>(Modulo.class))
                    .put(permiso.getModulo(), permiso.getNivel());
        }
        List<FilaPermisos> filas = perfiles.findAllByOrderByOrdenAscNombreAsc().stream()
                .sorted(Comparator.comparing(Perfil::getTipo))
                .map(perfil -> fila(perfil, porPerfil.getOrDefault(perfil.getId(), Map.of())))
                .toList();
        return new MatrizPermisos(List.of(Modulo.values()), filas);
    }

    /**
     * Sustituye la fila de un perfil. Los módulos que no vienen quedan en {@code NINGUNO}. {@code 404} si el
     * perfil no es de la entidad activa; {@code 422} si un módulo o nivel no existe o se intenta bajar un
     * permiso fijo.
     */
    @Transactional
    public FilaPermisos guardarFila(UUID perfilId, Map<String, String> fila) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Perfil perfil = perfiles.findById(perfilId).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        Map<Modulo, NivelPermiso> nueva = leer(fila);
        CatalogoPerfiles.fijosDe(perfil.getCodigo()).forEach((modulo, nivel) -> {
            if (nueva.get(modulo) == null || nueva.get(modulo).compareTo(nivel) < 0) {
                throw ExcepcionNegocio.campoInvalido("permisos." + modulo,
                        "Este permiso es fijo: el Administrador siempre lo tiene.");
            }
        });
        Map<Modulo, NivelPermiso> anterior = aMapa(permisos.findAllByPerfilId(perfilId));
        if (!anterior.equals(nueva)) {
            permisos.vaciarFila(perfilId, entidad);
            permisos.saveAllAndFlush(nueva.entrySet().stream()
                    .map(e -> new PermisoPerfil(perfilId, e.getKey(), e.getValue())).toList());
            auditor.registrar("permisos.cambiar", RECURSO, perfilId, Map.of(
                    "perfil", perfil.getCodigo(), "anterior", texto(anterior), "nuevo", texto(nueva)));
        }
        return fila(perfil, nueva);
    }

    /** Guarda la matriz inicial de unos perfiles recién creados (alta de la entidad). */
    void crearIniciales(List<Perfil> creados) {
        List<PermisoPerfil> nuevos = new ArrayList<>();
        for (Perfil perfil : creados) {
            CatalogoPerfiles.permisosIniciales(perfil.getCodigo())
                    .forEach((modulo, nivel) -> nuevos.add(new PermisoPerfil(perfil.getId(), modulo, nivel)));
        }
        permisos.saveAllAndFlush(nuevos);
    }

    private static Map<Modulo, NivelPermiso> leer(Map<String, String> fila) {
        Map<Modulo, NivelPermiso> resultado = new EnumMap<>(Modulo.class);
        fila.forEach((clave, valor) -> {
            Modulo modulo = Arrays.stream(Modulo.values()).filter(m -> m.name().equals(clave)).findFirst()
                    .orElseThrow(() -> ExcepcionNegocio.campoInvalido("permisos", "Módulo desconocido."));
            String nivel = valor == null ? "" : valor.toUpperCase(Locale.ROOT);
            if (nivel.equals(NINGUNO)) {
                return;
            }
            resultado.put(modulo, Arrays.stream(NivelPermiso.values()).filter(n -> n.name().equals(nivel))
                    .findFirst()
                    .orElseThrow(() -> ExcepcionNegocio.campoInvalido("permisos." + modulo,
                            "El nivel tiene que ser NINGUNO, VER o EDITAR.")));
        });
        return resultado;
    }

    private static Map<Modulo, NivelPermiso> aMapa(List<PermisoPerfil> fila) {
        Map<Modulo, NivelPermiso> mapa = new EnumMap<>(Modulo.class);
        fila.forEach(p -> mapa.put(p.getModulo(), p.getNivel()));
        return mapa;
    }

    private static FilaPermisos fila(Perfil perfil, Map<Modulo, NivelPermiso> permisos) {
        return new FilaPermisos(perfil.getId(), perfil.getCodigo(), perfil.getNombre(), perfil.getTipo(),
                permisos.isEmpty() ? Map.of() : new EnumMap<>(permisos),
                CatalogoPerfiles.fijosDe(perfil.getCodigo()).keySet());
    }

    private static String texto(Map<Modulo, NivelPermiso> permisos) {
        return permisos.entrySet().stream().map(e -> e.getValue().de(e.getKey())).collect(Collectors.joining(","));
    }
}

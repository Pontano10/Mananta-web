package es.mananta.documentos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.documentos.api.CarpetaVista;
import es.mananta.documentos.api.DatosCarpeta;

/**
 * Carpetas de la biblioteca de documentos (S23): crear, renombrar, mover y borrar. Hasta 3 niveles, sin
 * ciclos y con nombre único entre carpetas hermanas. Solo se borra una carpeta vacía.
 */
@Service
public class CarpetasService {

    private static final String RECURSO = "carpeta";

    private final CarpetaRepository carpetas;
    private final DocumentoRepository documentos;
    private final Auditor auditor;

    CarpetasService(CarpetaRepository carpetas, DocumentoRepository documentos, Auditor auditor) {
        this.carpetas = carpetas;
        this.documentos = documentos;
        this.auditor = auditor;
    }

    /** Todas las carpetas de la entidad, por nombre, con los documentos que contienen directamente. */
    @Transactional(readOnly = true)
    public List<CarpetaVista> listar() {
        ContextoEntidad.entidadActivaObligatoria();
        Map<UUID, Long> cuenta = new HashMap<>();
        for (Object[] fila : documentos.contarPorCarpeta()) {
            cuenta.put((UUID) fila[0], (Long) fila[1]);
        }
        return carpetas.findAllByOrderByNombreAsc().stream()
                .map(c -> vista(c, cuenta.getOrDefault(c.getId(), 0L))).toList();
    }

    @Transactional
    public CarpetaVista crear(DatosCarpeta datos) {
        ContextoEntidad.entidadActivaObligatoria();
        Map<UUID, Carpeta> todas = todas();
        String nombre = datos.nombre().strip();
        int nivel = nivelBajo(datos.padreId(), todas);
        if (nivel > Carpeta.MAX_NIVEL) {
            throw ExcepcionNegocio.campoInvalido("padreId", "Como mucho se pueden anidar 3 niveles de carpetas.");
        }
        comprobarNombre(nombre, datos.padreId(), null, todas);
        Carpeta carpeta = carpetas.saveAndFlush(new Carpeta(nombre, datos.padreId(), nivel));
        auditor.registrar("carpeta.crear", RECURSO, carpeta.getId(), Map.of("nivel", nivel));
        return vista(carpeta, 0);
    }

    /** Renombra o mueve una carpeta con todo lo que contiene. */
    @Transactional
    public CarpetaVista actualizar(UUID id, DatosCarpeta datos) {
        ContextoEntidad.entidadActivaObligatoria();
        Map<UUID, Carpeta> todas = todas();
        Carpeta carpeta = todas.get(id);
        if (carpeta == null) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        String nombre = datos.nombre().strip();
        UUID padre = datos.padreId();
        boolean mueve = !Objects.equals(padre, carpeta.getPadreId());
        int nivel = carpeta.getNivel();
        if (mueve) {
            if (padre != null && (padre.equals(id) || ancestros(padre, todas).contains(id))) {
                throw ExcepcionNegocio.campoInvalido("padreId", "Una carpeta no puede ir dentro de sí misma.");
            }
            nivel = nivelBajo(padre, todas);
            if (nivel + altura(id, todas) - 1 > Carpeta.MAX_NIVEL) {
                throw ExcepcionNegocio.campoInvalido("padreId", "Como mucho se pueden anidar 3 niveles de carpetas.");
            }
        }
        comprobarNombre(nombre, padre, id, todas);
        carpeta.colocar(nombre, padre, nivel);
        if (mueve) {
            renivelar(id, nivel, todas);
        }
        carpetas.flush();
        auditor.registrar("carpeta.editar", RECURSO, id, Map.of("movida", mueve));
        return vista(carpeta, 0);
    }

    /** Borra una carpeta vacía; con documentos o subcarpetas, {@code 409 carpeta_no_vacia}. */
    @Transactional
    public void borrar(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        Carpeta carpeta = obligatoria(id);
        if (carpetas.existsByPadreId(id) || documentos.existsByCarpetaId(id)) {
            throw new ExcepcionNegocio(CodigoError.CARPETA_NO_VACIA);
        }
        carpetas.delete(carpeta);
        carpetas.flush();
        auditor.registrar("carpeta.borrar", RECURSO, id, Map.of());
    }

    /** Comprueba que la carpeta existe en la entidad activa ({@code 422} en el campo indicado si no). */
    void comprobarExiste(UUID id, String campo) {
        if (id != null && carpetas.findById(id).isEmpty()) {
            throw ExcepcionNegocio.campoInvalido(campo, "La carpeta elegida no existe.");
        }
    }

    /** Carpetas desde la raíz hasta la indicada (incluida). */
    List<CarpetaVista> ruta(UUID id) {
        if (id == null) {
            return List.of();
        }
        Map<UUID, Carpeta> todas = todas();
        List<CarpetaVista> ruta = new ArrayList<>();
        for (UUID actual = id; actual != null && todas.containsKey(actual); actual = todas.get(actual).getPadreId()) {
            ruta.add(vista(todas.get(actual), 0));
        }
        Collections.reverse(ruta);
        return ruta;
    }

    /** Todas las carpetas por id (son pocas: la biblioteca de una entidad). */
    Map<UUID, Carpeta> todas() {
        return carpetas.findAllByOrderByNombreAsc().stream()
                .collect(Collectors.toMap(Carpeta::getId, Function.identity(), (a, b) -> a, java.util.LinkedHashMap::new));
    }

    private Carpeta obligatoria(UUID id) {
        return carpetas.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    /** Nivel que tendría una carpeta dentro de {@code padre}; {@code 422} si el padre no existe. */
    private static int nivelBajo(UUID padre, Map<UUID, Carpeta> todas) {
        if (padre == null) {
            return 1;
        }
        Carpeta carpetaPadre = todas.get(padre);
        if (carpetaPadre == null) {
            throw ExcepcionNegocio.campoInvalido("padreId", "La carpeta elegida no existe.");
        }
        return carpetaPadre.getNivel() + 1;
    }

    private static List<UUID> ancestros(UUID id, Map<UUID, Carpeta> todas) {
        List<UUID> resultado = new ArrayList<>();
        Carpeta actual = todas.get(id);
        while (actual != null && actual.getPadreId() != null && !resultado.contains(actual.getPadreId())) {
            resultado.add(actual.getPadreId());
            actual = todas.get(actual.getPadreId());
        }
        return resultado;
    }

    /** Niveles del subárbol que empieza en {@code id} (1 si no tiene subcarpetas). */
    private static int altura(UUID id, Map<UUID, Carpeta> todas) {
        int maxima = 0;
        for (Carpeta hija : todas.values()) {
            if (id.equals(hija.getPadreId())) {
                maxima = Math.max(maxima, altura(hija.getId(), todas));
            }
        }
        return maxima + 1;
    }

    private static void renivelar(UUID id, int nivel, Map<UUID, Carpeta> todas) {
        for (Carpeta hija : todas.values()) {
            if (id.equals(hija.getPadreId())) {
                hija.cambiarNivel(nivel + 1);
                renivelar(hija.getId(), nivel + 1, todas);
            }
        }
    }

    private static void comprobarNombre(String nombre, UUID padre, UUID propia, Map<UUID, Carpeta> todas) {
        String buscado = nombre.toLowerCase(Locale.ROOT);
        boolean repetido = todas.values().stream()
                .anyMatch(c -> !c.getId().equals(propia) && Objects.equals(c.getPadreId(), padre)
                        && c.getNombre().toLowerCase(Locale.ROOT).equals(buscado));
        if (repetido) {
            throw new ExcepcionNegocio(CodigoError.NOMBRE_REPETIDO, "Ya hay otra carpeta con ese nombre en el mismo sitio.");
        }
    }

    private static CarpetaVista vista(Carpeta c, long documentos) {
        return new CarpetaVista(c.getId(), c.getNombre(), c.getPadreId(), c.getNivel(), documentos);
    }
}

package es.mananta.censo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.api.CategoriaCuotaResumen;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.validacion.NombreCatalogo;

/**
 * Categorías de cuota de la entidad activa (S17). Siempre hay una por defecto, activa, que se propone en
 * las altas. Una categoría con hermanos no se borra: se desactiva. Una de otra entidad no se encuentra
 * (404), como si no existiera.
 */
@Service
public class CategoriasCuotaService {

    /** Categorías con las que empieza cada entidad; la primera es la de por defecto. */
    static final List<String> INICIALES = List.of("Adulto", "Menor", "Jubilado");
    private static final String RECURSO = "categoria_cuota";

    private final CategoriaCuotaRepository categorias;
    private final HermanoRepository hermanos;
    private final Auditor auditor;

    CategoriasCuotaService(CategoriaCuotaRepository categorias, HermanoRepository hermanos, Auditor auditor) {
        this.categorias = categorias;
        this.hermanos = hermanos;
        this.auditor = auditor;
    }

    /** Crea las categorías iniciales en la entidad activa si aún no tiene ninguna. Se llama al darla de alta. */
    @Transactional
    public void crearIniciales() {
        ContextoEntidad.entidadActivaObligatoria();
        if (!categorias.findAllByOrderByOrdenAscNombreAsc().isEmpty()) {
            return;
        }
        List<CategoriaCuota> nuevas = new ArrayList<>();
        for (int i = 0; i < INICIALES.size(); i++) {
            nuevas.add(new CategoriaCuota(INICIALES.get(i), i, i == 0));
        }
        categorias.saveAllAndFlush(nuevas);
    }

    @Transactional
    public List<CategoriaCuotaResumen> listar() {
        ContextoEntidad.entidadActivaObligatoria();
        crearIniciales();
        Map<UUID, Long> uso = usoPorCategoria();
        return categorias.findAllByOrderByOrdenAscNombreAsc().stream()
                .map(c -> resumen(c, uso.getOrDefault(c.getId(), 0L))).toList();
    }

    /** Añade una categoría activa al final. {@code 409 nombre_repetido} si ya hay una que se llama igual. */
    @Transactional
    public CategoriaCuotaResumen crear(String nombre) {
        ContextoEntidad.entidadActivaObligatoria();
        crearIniciales();
        String limpio = NombreCatalogo.normalizar(nombre);
        comprobarNombreLibre(limpio, null);
        int orden = categorias.findAllByOrderByOrdenAscNombreAsc().stream().mapToInt(CategoriaCuota::getOrden).max()
                .orElse(-1) + 1;
        CategoriaCuota categoria = categorias.saveAndFlush(new CategoriaCuota(limpio, orden, false));
        auditor.registrar("categoria_cuota.crear", RECURSO, categoria.getId(), Map.of("nombre", limpio));
        return resumen(categoria, 0);
    }

    @Transactional
    public CategoriaCuotaResumen renombrar(UUID id, String nombre) {
        CategoriaCuota categoria = buscar(id);
        String limpio = NombreCatalogo.normalizar(nombre);
        comprobarNombreLibre(limpio, id);
        if (!limpio.equals(categoria.getNombre())) {
            String anterior = categoria.getNombre();
            categoria.renombrar(limpio);
            categorias.saveAndFlush(categoria);
            auditor.registrar("categoria_cuota.renombrar", RECURSO, id, Map.of("anterior", anterior, "nombre", limpio));
        }
        return resumen(categoria);
    }

    /**
     * Activa o desactiva. Una desactivada no se asigna a fichas, pero las que ya la tienen la conservan.
     * La de por defecto no se desactiva ({@code 422}): antes hay que elegir otra por defecto.
     */
    @Transactional
    public CategoriaCuotaResumen activar(UUID id, boolean activa) {
        CategoriaCuota categoria = buscar(id);
        if (!activa && categoria.isPorDefecto()) {
            throw ExcepcionNegocio.campoInvalido("activa",
                    "La categoría por defecto no se puede desactivar. Elige antes otra por defecto.");
        }
        if (categoria.isActiva() != activa) {
            categoria.activar(activa);
            categorias.saveAndFlush(categoria);
            auditor.registrar(activa ? "categoria_cuota.activar" : "categoria_cuota.desactivar", RECURSO, id,
                    Map.of("nombre", categoria.getNombre()));
        }
        return resumen(categoria);
    }

    /** Marca la categoría (activa) como la que se propone en las altas. */
    @Transactional
    public List<CategoriaCuotaResumen> marcarPorDefecto(UUID id) {
        CategoriaCuota categoria = buscar(id);
        if (!categoria.isActiva()) {
            throw ExcepcionNegocio.campoInvalido("porDefecto", "Activa la categoría antes de marcarla por defecto.");
        }
        if (!categoria.isPorDefecto()) {
            categorias.findByPorDefectoTrue().ifPresent(anterior -> {
                anterior.marcarPorDefecto(false);
                categorias.saveAndFlush(anterior);
            });
            categoria.marcarPorDefecto(true);
            categorias.saveAndFlush(categoria);
            auditor.registrar("categoria_cuota.por_defecto", RECURSO, id, Map.of("nombre", categoria.getNombre()));
        }
        return listar();
    }

    /** Borra una categoría sin hermanos ({@code 409 en_uso} si alguno la tiene; la de por defecto, 422). */
    @Transactional
    public void borrar(UUID id) {
        CategoriaCuota categoria = buscar(id);
        if (categoria.isPorDefecto()) {
            throw ExcepcionNegocio.campoInvalido("porDefecto",
                    "La categoría por defecto no se puede borrar. Elige antes otra por defecto.");
        }
        if (hermanos.existsByCategoriaCuotaId(id)) {
            throw new ExcepcionNegocio(CodigoError.EN_USO,
                    "Hay hermanos con esta categoría. Cámbiales la categoría o desactívala en lugar de borrarla.");
        }
        categorias.delete(categoria);
        categorias.flush();
        auditor.registrar("categoria_cuota.borrar", RECURSO, id, Map.of("nombre", categoria.getNombre()));
    }

    /** Cambia el orden de presentación con todas las categorías, cada una una vez; si no, {@code 422}. */
    @Transactional
    public List<CategoriaCuotaResumen> ordenar(List<UUID> ids) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Map<UUID, CategoriaCuota> porId = categorias.findAllByOrderByOrdenAscNombreAsc().stream()
                .collect(Collectors.toMap(CategoriaCuota::getId, Function.identity()));
        if (ids.size() != porId.size() || !porId.keySet().equals(new HashSet<>(ids))) {
            throw ExcepcionNegocio.campoInvalido("ids", "La lista tiene que traer todas las categorías, una vez cada una.");
        }
        for (int i = 0; i < ids.size(); i++) {
            porId.get(ids.get(i)).ordenar(i);
        }
        categorias.flush();
        auditor.registrar("categoria_cuota.ordenar", RECURSO, entidad, Map.of());
        return listar();
    }

    // --- Para la ficha de hermano ----------------------------------------------------------------

    /** La categoría por defecto de la entidad activa (crea las iniciales si no tiene). */
    CategoriaCuota porDefecto() {
        crearIniciales();
        return categorias.findByPorDefectoTrue()
                .orElseThrow(() -> new IllegalStateException("La entidad no tiene categoría por defecto"));
    }

    /**
     * Categoría para asignar a una ficha. {@code 422} si no existe en la entidad activa (también si es de
     * otra) o si está desactivada y no es la que ya tenía la ficha.
     */
    CategoriaCuota paraAsignar(UUID id, UUID actual) {
        CategoriaCuota categoria = categorias.findById(id).orElseThrow(() -> ExcepcionNegocio.campoInvalido(
                "categoriaId", "Esa categoría no existe en la entidad."));
        if (!categoria.isActiva() && !id.equals(actual)) {
            throw ExcepcionNegocio.campoInvalido("categoriaId", "Esa categoría está desactivada: elige otra.");
        }
        return categoria;
    }

    /** Categoría de la entidad activa, o {@code null}. */
    CategoriaCuota buscarOpcional(UUID id) {
        return id == null ? null : categorias.findById(id).orElse(null);
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private CategoriaCuota buscar(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return categorias.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private void comprobarNombreLibre(String nombre, UUID propia) {
        if (categorias.existsByNombreIgnoreCaseAndIdNot(nombre, propia == null ? new UUID(0, 0) : propia)) {
            throw new ExcepcionNegocio(CodigoError.NOMBRE_REPETIDO);
        }
    }

    private Map<UUID, Long> usoPorCategoria() {
        return hermanos.contarPorCategoria().stream()
                .collect(Collectors.toMap(f -> (UUID) f[0], f -> (Long) f[1]));
    }

    private CategoriaCuotaResumen resumen(CategoriaCuota c) {
        return resumen(c, usoPorCategoria().getOrDefault(c.getId(), 0L));
    }

    private static CategoriaCuotaResumen resumen(CategoriaCuota c, long hermanos) {
        return new CategoriaCuotaResumen(c.getId(), c.getNombre(), c.isActiva(), c.isPorDefecto(), hermanos);
    }
}

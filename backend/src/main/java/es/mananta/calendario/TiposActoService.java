package es.mananta.calendario;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.calendario.api.TipoActoResumen;
import es.mananta.calendario.api.UsoTiposActo;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.validacion.NombreCatalogo;
import es.mananta.entidad.api.TipoEntidad;

/**
 * Actos propios de la entidad activa (S11). La entidad sale siempre del contexto validado en el
 * servidor: un acto de otra entidad no se encuentra (404), como si no existiera.
 */
@Service
public class TiposActoService {

    private static final String RECURSO = "tipo_acto";

    private final TipoActoRepository actos;
    private final EventoRepository eventos;
    private final Auditor auditor;
    private final List<UsoTiposActo> otrosUsos;

    TiposActoService(TipoActoRepository actos, EventoRepository eventos, Auditor auditor,
            List<UsoTiposActo> otrosUsos) {
        this.actos = actos;
        this.eventos = eventos;
        this.auditor = auditor;
        this.otrosUsos = List.copyOf(otrosUsos);
    }

    /** Crea en la entidad activa los actos iniciales de su tipo. Se llama una vez, al dar de alta la entidad. */
    @Transactional
    public List<TipoActoResumen> crearIniciales(TipoEntidad tipo) {
        ContextoEntidad.entidadActivaObligatoria();
        List<String> nombres = CatalogoActos.de(tipo);
        List<TipoActo> nuevos = new ArrayList<>();
        for (int i = 0; i < nombres.size(); i++) {
            nuevos.add(new TipoActo(nombres.get(i), i));
        }
        return actos.saveAllAndFlush(nuevos).stream().map(TipoActo::resumen).toList();
    }

    @Transactional(readOnly = true)
    public List<TipoActoResumen> listar() {
        ContextoEntidad.entidadActivaObligatoria();
        return actos.findAllByOrderByOrdenAscNombreAsc().stream().map(TipoActo::resumen).toList();
    }

    /** Añade un acto al final de la lista. {@code 409 nombre_repetido} si ya hay uno que se llama igual. */
    @Transactional
    public TipoActoResumen crear(String nombre) {
        ContextoEntidad.entidadActivaObligatoria();
        String limpio = NombreCatalogo.normalizar(nombre);
        comprobarNombreLibre(limpio, null);
        int orden = actos.findAllByOrderByOrdenAscNombreAsc().stream().mapToInt(TipoActo::getOrden).max()
                .orElse(-1) + 1;
        TipoActo acto = actos.saveAndFlush(new TipoActo(limpio, orden));
        auditor.registrar("tipo_acto.crear", RECURSO, acto.getId(), Map.of("nombre", limpio));
        return acto.resumen();
    }

    @Transactional
    public TipoActoResumen renombrar(UUID id, String nombre) {
        TipoActo acto = buscar(id);
        String limpio = NombreCatalogo.normalizar(nombre);
        comprobarNombreLibre(limpio, id);
        if (!limpio.equals(acto.getNombre())) {
            String anterior = acto.getNombre();
            acto.renombrar(limpio);
            actos.saveAndFlush(acto);
            auditor.registrar("tipo_acto.renombrar", RECURSO, id, Map.of("anterior", anterior, "nombre", limpio));
        }
        return acto.resumen();
    }

    /**
     * Borra el acto. Uno que tenga eventos en el calendario (S22) o que use otro módulo, como las
     * convocatorias (S24), no se puede borrar ({@code 409 en_uso}).
     */
    @Transactional
    public void borrar(UUID id) {
        TipoActo acto = buscar(id);
        if (eventos.existsByTipoActoId(id) || otrosUsos.stream().anyMatch(uso -> uso.enUso(id))) {
            throw new ExcepcionNegocio(CodigoError.EN_USO);
        }
        actos.delete(acto);
        actos.flush();
        auditor.registrar("tipo_acto.borrar", RECURSO, id, Map.of("nombre", acto.getNombre()));
    }

    /**
     * Cambia el orden de presentación. La lista tiene que traer exactamente los actos de la entidad
     * activa, cada uno una vez; si no, {@code 422}.
     */
    @Transactional
    public List<TipoActoResumen> ordenar(List<UUID> ids) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Map<UUID, TipoActo> porId = actos.findAllByOrderByOrdenAscNombreAsc().stream()
                .collect(Collectors.toMap(TipoActo::getId, Function.identity()));
        if (ids.size() != porId.size() || !porId.keySet().equals(new HashSet<>(ids))) {
            throw ExcepcionNegocio.campoInvalido("ids", "La lista tiene que traer todos los actos, una vez cada uno.");
        }
        for (int i = 0; i < ids.size(); i++) {
            porId.get(ids.get(i)).ordenar(i);
        }
        actos.flush();
        auditor.registrar("tipo_acto.ordenar", RECURSO, entidad, Map.of());
        return listar();
    }

    private TipoActo buscar(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return actos.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private void comprobarNombreLibre(String nombre, UUID propio) {
        if (actos.existsByNombreIgnoreCaseAndIdNot(nombre, propio == null ? new UUID(0, 0) : propio)) {
            throw new ExcepcionNegocio(CodigoError.NOMBRE_REPETIDO);
        }
    }
}

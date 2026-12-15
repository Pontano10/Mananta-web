package es.mananta.acceso;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.api.PerfilResumen;
import es.mananta.acceso.api.TipoPerfil;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.validacion.NombreCatalogo;
import es.mananta.entidad.api.TipoEntidad;

/**
 * Perfiles de la entidad activa (ADR-0004). Los cargos (S11) y los perfiles personalizados (S12) los edita
 * la entidad; sus permisos, en la matriz ({@link MatrizPermisosService}). Un perfil de otra entidad no se
 * encuentra (404), como si no existiera.
 */
@Service
public class PerfilService {

    private static final String RECURSO = "perfil";
    private static final int LARGO_CODIGO = 40;

    private final PerfilRepository perfiles;
    private final MatrizPermisosService matriz;
    private final Auditor auditor;

    PerfilService(PerfilRepository perfiles, MatrizPermisosService matriz, Auditor auditor) {
        this.perfiles = perfiles;
        this.matriz = matriz;
        this.auditor = auditor;
    }

    /**
     * Crea en la entidad activa los perfiles base y los cargos predefinidos del tipo. Se llama una vez,
     * al dar de alta la entidad.
     */
    @Transactional
    public List<PerfilResumen> crearPerfilesIniciales(TipoEntidad tipo) {
        ContextoEntidad.entidadActivaObligatoria();
        List<Perfil> nuevos = new ArrayList<>();
        int orden = 0;
        for (CatalogoPerfiles.Definicion definicion : CatalogoPerfiles.de(tipo)) {
            nuevos.add(new Perfil(definicion.codigo(), definicion.nombre(), definicion.tipo(), definicion.editable(),
                    orden++));
        }
        List<Perfil> creados = perfiles.saveAllAndFlush(nuevos);
        matriz.crearIniciales(creados);
        return creados.stream().map(Perfil::resumen).toList();
    }

    /** Perfiles de la entidad activa, en orden de presentación. */
    @Transactional(readOnly = true)
    public List<PerfilResumen> perfiles() {
        ContextoEntidad.entidadActivaObligatoria();
        return perfiles.findAllByOrderByOrdenAscNombreAsc().stream().map(Perfil::resumen).toList();
    }

    /** Cargos o perfiles personalizados de la entidad activa, en orden de presentación. */
    @Transactional(readOnly = true)
    public List<PerfilResumen> listar(TipoPerfil tipo) {
        ContextoEntidad.entidadActivaObligatoria();
        return perfiles.findAllByTipoOrderByOrdenAscNombreAsc(editable(tipo)).stream().map(Perfil::resumen).toList();
    }

    /**
     * Añade un cargo o un perfil personalizado al final. Su código interno sale del nombre y no cambia
     * aunque se renombre; empieza sin permisos. {@code 409 nombre_repetido} si ya hay un perfil que se
     * llama igual.
     */
    @Transactional
    public PerfilResumen crear(TipoPerfil tipo, String nombre) {
        ContextoEntidad.entidadActivaObligatoria();
        String limpio = NombreCatalogo.normalizar(nombre);
        comprobarNombreLibre(limpio, null);
        Perfil perfil = perfiles.saveAndFlush(new Perfil(codigoLibre(limpio), limpio, editable(tipo), true,
                perfiles.ordenMaximo() + 1));
        auditor.registrar(accion(tipo, "crear"), RECURSO, perfil.getId(), Map.of("nombre", limpio));
        return perfil.resumen();
    }

    @Transactional
    public PerfilResumen renombrar(TipoPerfil tipo, UUID id, String nombre) {
        Perfil perfil = editableDe(tipo, id);
        String limpio = NombreCatalogo.normalizar(nombre);
        comprobarNombreLibre(limpio, id);
        if (!limpio.equals(perfil.getNombre())) {
            String anterior = perfil.getNombre();
            perfil.renombrar(limpio);
            perfiles.saveAndFlush(perfil);
            auditor.registrar(accion(tipo, "renombrar"), RECURSO, id, Map.of("anterior", anterior, "nombre", limpio));
        }
        return perfil.resumen();
    }

    /**
     * Borra el cargo o perfil personalizado (y su fila de la matriz). {@code 409 en_uso} si alguien lo tiene
     * o está en una invitación pendiente.
     */
    @Transactional
    public void borrar(TipoPerfil tipo, UUID id) {
        Perfil perfil = editableDe(tipo, id);
        if (perfiles.enUso(perfil.getEntidadId(), id, perfil.getCodigo())) {
            throw new ExcepcionNegocio(CodigoError.EN_USO,
                    "Hay personas o invitaciones con este perfil. Quítaselo antes de borrarlo.");
        }
        perfiles.delete(perfil);
        perfiles.flush();
        auditor.registrar(accion(tipo, "borrar"), RECURSO, id, Map.of("nombre", perfil.getNombre()));
    }

    /**
     * Cambia el orden de los cargos (detrás de los perfiles base) o de los personalizados (detrás de los
     * cargos). La lista tiene que traer exactamente los de ese tipo de la entidad activa, cada uno una vez;
     * si no, {@code 422}.
     */
    @Transactional
    public List<PerfilResumen> ordenar(TipoPerfil tipo, List<UUID> ids) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        TipoPerfil propio = editable(tipo);
        List<Perfil> todos = perfiles.findAllByOrderByOrdenAscNombreAsc();
        Map<UUID, Perfil> delTipo = todos.stream().filter(p -> p.getTipo() == propio)
                .collect(Collectors.toMap(Perfil::getId, Function.identity()));
        if (ids.size() != delTipo.size() || !delTipo.keySet().equals(new HashSet<>(ids))) {
            throw ExcepcionNegocio.campoInvalido("ids", "La lista tiene que traer todos, una vez cada uno.");
        }
        int inicio = todos.stream().filter(p -> p.getTipo().compareTo(propio) < 0).mapToInt(Perfil::getOrden).max()
                .orElse(-1) + 1;
        for (int i = 0; i < ids.size(); i++) {
            delTipo.get(ids.get(i)).ordenar(inicio + i);
        }
        perfiles.flush();
        auditor.registrar(accion(tipo, "ordenar"), RECURSO, entidad, Map.of());
        return listar(propio);
    }

    /** Los perfiles base no se crean, renombran ni borran. */
    private static TipoPerfil editable(TipoPerfil tipo) {
        if (tipo == TipoPerfil.BASE) {
            throw new IllegalArgumentException("Los perfiles base no se editan");
        }
        return tipo;
    }

    private static String accion(TipoPerfil tipo, String verbo) {
        return (tipo == TipoPerfil.CARGO ? "cargo." : "perfil_personalizado.") + verbo;
    }

    private Perfil editableDe(TipoPerfil tipo, UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        TipoPerfil propio = editable(tipo);
        return perfiles.findById(id)
                .filter(perfil -> perfil.getTipo() == propio)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private void comprobarNombreLibre(String nombre, UUID propio) {
        if (perfiles.existsByNombreIgnoreCaseAndIdNot(nombre, propio == null ? new UUID(0, 0) : propio)) {
            throw new ExcepcionNegocio(CodigoError.NOMBRE_REPETIDO);
        }
    }

    /** «Vicepresidencia 3.ª» → {@code VICEPRESIDENCIA_3_A}; con sufijo si ya existe en la entidad. */
    static String codigoDe(String nombre) {
        String sinTildes = Normalizer.normalize(nombre, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        String codigo = sinTildes.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_").replaceAll("^_+|_+$", "");
        if (codigo.isEmpty() || !Character.isLetter(codigo.charAt(0))) {
            codigo = "CARGO_" + codigo;
        }
        // Deja sitio para el sufijo de repetición («_99»).
        if (codigo.length() > LARGO_CODIGO - 4) {
            codigo = codigo.substring(0, LARGO_CODIGO - 4);
        }
        return codigo.replaceAll("_+$", "");
    }

    private String codigoLibre(String nombre) {
        String base = codigoDe(nombre);
        Set<String> usados = perfiles.findAllByOrderByOrdenAscNombreAsc().stream().map(Perfil::getCodigo)
                .collect(Collectors.toSet());
        String codigo = base;
        for (int n = 2; usados.contains(codigo); n++) {
            codigo = base + "_" + n;
        }
        return codigo;
    }
}

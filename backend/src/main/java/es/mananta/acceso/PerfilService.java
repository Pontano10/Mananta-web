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
 * Perfiles de la entidad activa (ADR-0004). Los cargos los edita la entidad (S11); la matriz de permisos
 * llega en S12. Un cargo de otra entidad no se encuentra (404), como si no existiera.
 */
@Service
public class PerfilService {

    private static final String RECURSO = "perfil";
    private static final int LARGO_CODIGO = 40;

    private final PerfilRepository perfiles;
    private final Auditor auditor;

    PerfilService(PerfilRepository perfiles, Auditor auditor) {
        this.perfiles = perfiles;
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
        return perfiles.saveAllAndFlush(nuevos).stream().map(Perfil::resumen).toList();
    }

    /** Perfiles de la entidad activa, en orden de presentación. */
    @Transactional(readOnly = true)
    public List<PerfilResumen> perfiles() {
        ContextoEntidad.entidadActivaObligatoria();
        return perfiles.findAllByOrderByOrdenAscNombreAsc().stream().map(Perfil::resumen).toList();
    }

    /** Cargos de la entidad activa, en orden de presentación. */
    @Transactional(readOnly = true)
    public List<PerfilResumen> cargos() {
        ContextoEntidad.entidadActivaObligatoria();
        return perfiles.findAllByTipoOrderByOrdenAscNombreAsc(TipoPerfil.CARGO).stream().map(Perfil::resumen).toList();
    }

    /**
     * Añade un cargo al final. Su código interno sale del nombre y no cambia aunque se renombre.
     * {@code 409 nombre_repetido} si ya hay un perfil que se llama igual.
     */
    @Transactional
    public PerfilResumen crearCargo(String nombre) {
        ContextoEntidad.entidadActivaObligatoria();
        String limpio = NombreCatalogo.normalizar(nombre);
        comprobarNombreLibre(limpio, null);
        Perfil cargo = perfiles.saveAndFlush(new Perfil(codigoLibre(limpio), limpio, TipoPerfil.CARGO, true,
                perfiles.ordenMaximo() + 1));
        auditor.registrar("cargo.crear", RECURSO, cargo.getId(), Map.of("nombre", limpio));
        return cargo.resumen();
    }

    @Transactional
    public PerfilResumen renombrarCargo(UUID id, String nombre) {
        Perfil cargo = cargo(id);
        String limpio = NombreCatalogo.normalizar(nombre);
        comprobarNombreLibre(limpio, id);
        if (!limpio.equals(cargo.getNombre())) {
            String anterior = cargo.getNombre();
            cargo.renombrar(limpio);
            perfiles.saveAndFlush(cargo);
            auditor.registrar("cargo.renombrar", RECURSO, id, Map.of("anterior", anterior, "nombre", limpio));
        }
        return cargo.resumen();
    }

    /** Borra el cargo. {@code 409 en_uso} si alguien lo tiene o está en una invitación pendiente. */
    @Transactional
    public void borrarCargo(UUID id) {
        Perfil cargo = cargo(id);
        if (perfiles.enUso(cargo.getEntidadId(), id, cargo.getCodigo())) {
            throw new ExcepcionNegocio(CodigoError.EN_USO,
                    "Hay personas o invitaciones con este cargo. Quítaselo antes de borrarlo.");
        }
        perfiles.delete(cargo);
        perfiles.flush();
        auditor.registrar("cargo.borrar", RECURSO, id, Map.of("nombre", cargo.getNombre()));
    }

    /**
     * Cambia el orden de los cargos, que van siempre detrás de los perfiles base. La lista tiene que traer
     * exactamente los cargos de la entidad activa, cada uno una vez; si no, {@code 422}.
     */
    @Transactional
    public List<PerfilResumen> ordenarCargos(List<UUID> ids) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        List<Perfil> todos = perfiles.findAllByOrderByOrdenAscNombreAsc();
        Map<UUID, Perfil> cargos = todos.stream().filter(p -> p.getTipo() == TipoPerfil.CARGO)
                .collect(Collectors.toMap(Perfil::getId, Function.identity()));
        if (ids.size() != cargos.size() || !cargos.keySet().equals(new HashSet<>(ids))) {
            throw ExcepcionNegocio.campoInvalido("ids", "La lista tiene que traer todos los cargos, una vez cada uno.");
        }
        int inicio = todos.stream().filter(p -> p.getTipo() == TipoPerfil.BASE).mapToInt(Perfil::getOrden).max()
                .orElse(-1) + 1;
        for (int i = 0; i < ids.size(); i++) {
            cargos.get(ids.get(i)).ordenar(inicio + i);
        }
        perfiles.flush();
        auditor.registrar("cargo.ordenar", RECURSO, entidad, Map.of());
        return cargos();
    }

    private Perfil cargo(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return perfiles.findById(id)
                .filter(perfil -> perfil.getTipo() == TipoPerfil.CARGO)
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

package es.mananta.donativos;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.api.DatosFiscalesHermano;
import es.mananta.censo.api.HermanoReferencia;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.cifrado.Cifrador;
import es.mananta.comun.cifrado.HuellaBusqueda;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.InterceptorPermisos;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.validacion.Identificadores;
import es.mananta.donativos.api.DatosDonante;
import es.mananta.donativos.api.DonanteVista;
import es.mananta.donativos.api.NaturalezaDonante;
import es.mananta.donativos.api.PaginaDonantes;

/**
 * Donantes de la entidad activa (S41): hermanos o terceros, siempre con NIF. NIF y domicilio se guardan cifrados; el
 * NIF no se repite en la entidad (huella) y un hermano es donante una sola vez. Los datos de un hermano se copian al
 * crear el donante y no se sincronizan después.
 */
@Service
public class DonantesService {

    static final int TAMANO_PAGINA = 50;
    private static final String AMBITO_NIF = "nif-donante";
    private static final String MENSAJE_NIF_REPETIDO = "Ya hay otro donante con ese NIF.";

    private final JdbcClient jdbc;
    private final Cifrador cifrador;
    private final HuellaBusqueda huellas;
    private final ContactosCensoService censo;
    private final Auditor auditor;

    DonantesService(JdbcClient jdbc, Cifrador cifrador, HuellaBusqueda huellas, ContactosCensoService censo,
            Auditor auditor) {
        this.jdbc = jdbc;
        this.cifrador = cifrador;
        this.huellas = huellas;
        this.censo = censo;
        this.auditor = auditor;
    }

    /** Donante tal como lo usan los donativos y los certificados (datos en claro). */
    record Donante(UUID id, NaturalezaDonante naturaleza, String nombreCompleto, String nif, String domicilio,
            String codigoPostal, String localidad, boolean archivado) {
    }

    private static final String SELECT_DONANTE = """
            SELECT id, naturaleza, nombre, apellido1, apellido2, nif_cifrado, domicilio_cifrado, codigo_postal_cifrado,
                   localidad, archivado
              FROM donante WHERE entidad_id = :e""";

    private Donante donante(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Donante(rs.getObject("id", UUID.class), NaturalezaDonante.valueOf(rs.getString("naturaleza")),
                nombreCompleto(rs.getString("nombre"), rs.getString("apellido1"), rs.getString("apellido2")),
                cifrador.descifrar(rs.getString("nif_cifrado")), descifrar(rs.getString("domicilio_cifrado")),
                descifrar(rs.getString("codigo_postal_cifrado")), rs.getString("localidad"), rs.getBoolean("archivado"));
    }

    Optional<Donante> buscar(UUID entidad, UUID id) {
        return jdbc.sql(SELECT_DONANTE + " AND id = :id").param("e", entidad).param("id", id)
                .query((rs, n) -> donante(rs)).optional();
    }

    /** Varios donantes de la entidad en una sola consulta (para el ZIP de certificados). */
    Map<UUID, Donante> buscarVarios(UUID entidad, java.util.Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Donante> resultado = new HashMap<>();
        jdbc.sql(SELECT_DONANTE + " AND id IN (:ids)").param("e", entidad).param("ids", ids)
                .query((rs, n) -> donante(rs)).list().forEach(d -> resultado.put(d.id(), d));
        return resultado;
    }

    /**
     * Los donantes guardados antes de {@code V40} llevan el código postal en claro: al arrancar se cifra y se borra la
     * columna en claro (la provincia ya la rellenó la migración). Idempotente y seguro con varias instancias.
     */
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    @Transactional
    public void cifrarCodigosPostalesAntiguos() {
        List<Map.Entry<UUID, String>> pendientes = jdbc
                .sql("SELECT id, codigo_postal FROM donante WHERE codigo_postal IS NOT NULL")
                .query((rs, n) -> Map.entry(rs.getObject("id", UUID.class), rs.getString("codigo_postal"))).list();
        for (Map.Entry<UUID, String> p : pendientes) {
            jdbc.sql("""
                    UPDATE donante SET codigo_postal_cifrado = :c, codigo_postal = NULL
                     WHERE id = :id AND codigo_postal IS NOT NULL""")
                    .param("c", cifrador.cifrar(p.getValue())).param("id", p.getKey()).update();
        }
    }

    String descifrar(String cifrado) {
        return cifrado == null ? null : cifrador.descifrar(cifrado);
    }

    static String nombreCompleto(String nombre, String apellido1, String apellido2) {
        return Stream.of(nombre, apellido1, apellido2).filter(p -> p != null && !p.isBlank())
                .collect(Collectors.joining(" "));
    }

    /** NIF con solo sus cuatro últimos caracteres a la vista. */
    static String enmascarar(String nif) {
        if (nif == null) {
            return null;
        }
        return nif.length() <= 4 ? "****" : "*".repeat(nif.length() - 4) + nif.substring(nif.length() - 4);
    }

    private static final String SELECT = """
            SELECT d.id, d.hermano_id, d.naturaleza, d.nombre, d.apellido1, d.apellido2, d.nif_cifrado,
                   d.domicilio_cifrado, d.codigo_postal_cifrado, d.localidad, d.correo, d.nota, d.archivado, d.version,
                   (SELECT count(*) FROM donativo x WHERE x.entidad_id = d.entidad_id AND x.donante_id = d.id) AS donativos
              FROM donante d
            """;

    private DonanteVista vista(java.sql.ResultSet rs, boolean completo) throws java.sql.SQLException {
        String nif = cifrador.descifrar(rs.getString("nif_cifrado"));
        String domicilio = rs.getString("domicilio_cifrado");
        String nombre = rs.getString("nombre");
        String apellido1 = rs.getString("apellido1");
        String apellido2 = rs.getString("apellido2");
        return new DonanteVista(rs.getObject("id", UUID.class), rs.getObject("hermano_id", UUID.class),
                NaturalezaDonante.valueOf(rs.getString("naturaleza")), nombre, apellido1, apellido2,
                nombreCompleto(nombre, apellido1, apellido2), completo ? nif : enmascarar(nif),
                completo && domicilio != null ? cifrador.descifrar(domicilio) : null,
                completo ? descifrar(rs.getString("codigo_postal_cifrado")) : null, rs.getString("localidad"), rs.getString("correo"), rs.getString("nota"), rs.getBoolean("archivado"),
                rs.getLong("donativos"), rs.getLong("version"));
    }

    @Transactional(readOnly = true)
    public PaginaDonantes listar(String texto, boolean archivados, int pagina) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (pagina < 0) {
            throw ExcepcionNegocio.campoInvalido("pagina", "La página no puede ser negativa.");
        }
        StringBuilder donde = new StringBuilder(" WHERE d.entidad_id = :e");
        Map<String, Object> p = new HashMap<>();
        p.put("e", entidad);
        if (!archivados) {
            donde.append(" AND NOT d.archivado");
        }
        if (texto != null && !texto.isBlank()) {
            String limpio = texto.strip();
            String nif = Identificadores.normalizarDocumento(limpio);
            donde.append(" AND (concat_ws(' ', d.nombre, d.apellido1, d.apellido2) ILIKE :q OR d.nif_huella = :h)");
            p.put("q", "%" + limpio.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
            p.put("h", nif == null ? "" : huellas.huella(AMBITO_NIF, nif));
        }
        var cuenta = jdbc.sql("SELECT count(*) FROM donante d" + donde);
        p.forEach(cuenta::param);
        long total = cuenta.query(Long.class).single();
        var datos = jdbc.sql(SELECT + donde
                + " ORDER BY lower(concat_ws(' ', d.nombre, d.apellido1, d.apellido2)), d.id LIMIT :l OFFSET :o");
        p.forEach(datos::param);
        datos.param("l", TAMANO_PAGINA).param("o", (long) pagina * TAMANO_PAGINA);
        List<DonanteVista> elementos = datos.query((rs, n) -> vista(rs, false)).list();
        return new PaginaDonantes(elementos, pagina, TAMANO_PAGINA, total);
    }

    /**
     * Un donante. Con EDITAR, con NIF y domicilio completos; con solo VER, NIF enmascarado y sin domicilio (E10): los
     * datos fiscales completos son para quien gestiona.
     */
    @Transactional(readOnly = true)
    public DonanteVista detalle(UUID id) {
        boolean completo = InterceptorPermisos.cumple(ContextoEntidad.permisos(), Modulo.DONATIVOS, NivelPermiso.EDITAR);
        return leer(ContextoEntidad.entidadActivaObligatoria(), id, completo);
    }

    private DonanteVista leer(UUID entidad, UUID id) {
        return leer(entidad, id, true);
    }

    private DonanteVista leer(UUID entidad, UUID id, boolean completo) {
        return jdbc.sql(SELECT + " WHERE d.entidad_id = :e AND d.id = :id").param("e", entidad).param("id", id)
                .query((rs, n) -> vista(rs, completo)).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    @Transactional
    public DonanteVista crear(DatosDonante datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return insertar(entidad, normalizar(entidad, datos, null), null);
    }

    /** Hermanos activos para elegir al crear un donante desde el censo (número y nombre, como mucho 20). */
    @Transactional(readOnly = true)
    public List<HermanoReferencia> buscarHermanos(String texto) {
        exigirCenso("buscar hermanos");
        return censo.buscarActivos(texto);
    }

    /**
     * Da de alta como donante a un hermano de la entidad, copiando nombre, apellidos, DNI y domicilio de su ficha.
     * {@code 409 ya_es_donante}, {@code 422 sin_dni} si su ficha no tiene un DNI o NIE válido.
     */
    @Transactional
    public DonanteVista crearDesdeHermano(UUID hermanoId) {
        exigirCenso("dar de alta un donante desde el censo");
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        DatosFiscalesHermano h = censo.datosFiscales(hermanoId)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        boolean yaEs = jdbc.sql("SELECT EXISTS (SELECT 1 FROM donante WHERE entidad_id = :e AND hermano_id = :h)")
                .param("e", entidad).param("h", hermanoId).query(Boolean.class).single();
        if (yaEs) {
            throw new ExcepcionNegocio(CodigoError.YA_ES_DONANTE);
        }
        if (h.dni() == null || !Identificadores.esDniONieValido(h.dni())) {
            throw new ExcepcionNegocio(CodigoError.SIN_DNI);
        }
        String cp = h.codigoPostal() != null && h.codigoPostal().strip().matches("\\d{5}") ? h.codigoPostal().strip()
                : null;
        DatosDonante datos = new DatosDonante(NaturalezaDonante.FISICA, recortar(h.nombre(), 150),
                recortar(h.apellido1(), 80), recortar(h.apellido2(), 80), h.dni(), recortar(h.direccion(), 200), cp,
                recortar(h.localidad(), 100), recortar(h.email(), 254), null, null);
        return insertar(entidad, normalizar(entidad, datos, null), hermanoId);
    }

    /** Copiar datos del censo exige poder verlo: sin CENSO:VER, 403 (E10). */
    private static void exigirCenso(String accion) {
        if (!InterceptorPermisos.cumple(ContextoEntidad.permisos(), Modulo.CENSO, NivelPermiso.VER)) {
            throw new AccessDeniedException("Sin permiso " + NivelPermiso.VER.de(Modulo.CENSO) + " para " + accion);
        }
    }

    private DonanteVista insertar(UUID entidad, Normalizado n, UUID hermanoId) {
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("""
                    INSERT INTO donante (id, entidad_id, hermano_id, naturaleza, nombre, apellido1, apellido2, nif_cifrado,
                           nif_huella, domicilio_cifrado, codigo_postal_cifrado, provincia, localidad, correo, nota)
                    VALUES (:id, :e, :h, :nat, :n, :a1, :a2, :nc, :nh, :dc, :cp, :prov, :loc, :c, :nota)""")
                    .param("id", id).param("e", entidad).param("h", hermanoId).param("nat", n.naturaleza().name())
                    .param("n", n.nombre()).param("a1", n.apellido1()).param("a2", n.apellido2())
                    .param("nc", cifrador.cifrar(n.nif())).param("nh", n.huella())
                    .param("dc", n.domicilio() == null ? null : cifrador.cifrar(n.domicilio()))
                    .param("cp", n.codigoPostal() == null ? null : cifrador.cifrar(n.codigoPostal()))
                    .param("prov", n.codigoPostal() == null ? null : n.codigoPostal().substring(0, 2))
                    .param("loc", n.localidad()).param("c", n.correo())
                    .param("nota", n.nota()).update();
        } catch (DuplicateKeyException e) {
            throw duplicado(e);
        }
        // Sin NIF ni domicilio: la auditoría no guarda lo que se cifra.
        Map<String, Object> detalle = new HashMap<>();
        detalle.put("naturaleza", n.naturaleza().name());
        if (hermanoId != null) {
            detalle.put("hermano", hermanoId);
        }
        auditor.registrar("donante.crear", "donante", id, detalle);
        return leer(entidad, id);
    }

    private static ExcepcionNegocio duplicado(DuplicateKeyException e) {
        String causa = String.valueOf(e.getMostSpecificCause().getMessage());
        if (causa.contains("uq_donante_hermano")) {
            return new ExcepcionNegocio(CodigoError.YA_ES_DONANTE);
        }
        return new ExcepcionNegocio(CodigoError.NIF_REPETIDO, MENSAJE_NIF_REPETIDO);
    }

    @Transactional
    public DonanteVista modificar(UUID id, DatosDonante datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        long version = jdbc.sql("SELECT version FROM donante WHERE entidad_id = :e AND id = :id FOR UPDATE")
                .param("e", entidad).param("id", id).query(Long.class).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        if (datos.version() == null || datos.version() != version) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO,
                    "Otra persona ha cambiado este donante. Recarga la página y vuelve a intentarlo.");
        }
        Normalizado n = normalizar(entidad, datos, id);
        try {
            jdbc.sql("""
                    UPDATE donante SET naturaleza = :nat, nombre = :n, apellido1 = :a1, apellido2 = :a2,
                           nif_cifrado = :nc, nif_huella = :nh, domicilio_cifrado = :dc, codigo_postal_cifrado = :cp,
                           provincia = :prov, codigo_postal = NULL,
                           localidad = :loc, correo = :c, nota = :nota, version = version + 1
                     WHERE entidad_id = :e AND id = :id""")
                    .param("nat", n.naturaleza().name()).param("n", n.nombre()).param("a1", n.apellido1())
                    .param("a2", n.apellido2()).param("nc", cifrador.cifrar(n.nif())).param("nh", n.huella())
                    .param("dc", n.domicilio() == null ? null : cifrador.cifrar(n.domicilio()))
                    .param("cp", n.codigoPostal() == null ? null : cifrador.cifrar(n.codigoPostal()))
                    .param("prov", n.codigoPostal() == null ? null : n.codigoPostal().substring(0, 2))
                    .param("loc", n.localidad()).param("c", n.correo())
                    .param("nota", n.nota()).param("e", entidad).param("id", id).update();
        } catch (DuplicateKeyException e) {
            throw duplicado(e);
        }
        auditor.registrar("donante.modificar", "donante", id, Map.of("naturaleza", n.naturaleza().name()));
        return leer(entidad, id);
    }

    @Transactional
    public DonanteVista archivar(UUID id, boolean archivado) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        int filas = jdbc.sql("UPDATE donante SET archivado = :a, version = version + 1 WHERE entidad_id = :e AND id = :id")
                .param("a", archivado).param("e", entidad).param("id", id).update();
        if (filas == 0) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        auditor.registrar(archivado ? "donante.archivar" : "donante.recuperar", "donante", id, Map.of());
        return leer(entidad, id);
    }

    /** Borra un donante sin donativos; con alguno (aunque esté anulado), {@code 409 en_uso}. */
    @Transactional
    public void borrar(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        jdbc.sql("SELECT id FROM donante WHERE entidad_id = :e AND id = :id FOR UPDATE").param("e", entidad)
                .param("id", id).query(UUID.class).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        boolean usado = jdbc.sql("SELECT EXISTS (SELECT 1 FROM donativo WHERE entidad_id = :e AND donante_id = :id)")
                .param("e", entidad).param("id", id).query(Boolean.class).single();
        if (usado) {
            throw new ExcepcionNegocio(CodigoError.EN_USO,
                    "Este donante tiene donativos y no se puede borrar. Puedes archivarlo.");
        }
        jdbc.sql("DELETE FROM donante WHERE entidad_id = :e AND id = :id").param("e", entidad).param("id", id).update();
        auditor.registrar("donante.borrar", "donante", id, Map.of());
    }

    private record Normalizado(NaturalezaDonante naturaleza, String nombre, String apellido1, String apellido2,
            String nif, String huella, String domicilio, String codigoPostal, String localidad, String correo,
            String nota) {
    }

    private Normalizado normalizar(UUID entidad, DatosDonante d, UUID propio) {
        String nif = Identificadores.normalizarDocumento(d.nif());
        if (nif == null || !Identificadores.esNifValido(nif)) {
            throw ExcepcionNegocio.campoInvalido("nif", "El NIF no es válido.");
        }
        boolean fisica = d.naturaleza() == NaturalezaDonante.FISICA;
        String apellido1 = fisica ? limpia(d.apellido1()) : null;
        String apellido2 = fisica ? limpia(d.apellido2()) : null;
        if (fisica && apellido1 == null) {
            throw ExcepcionNegocio.campoInvalido("apellido1", "Indica al menos el primer apellido.");
        }
        if (!fisica && (limpia(d.apellido1()) != null || limpia(d.apellido2()) != null)) {
            throw ExcepcionNegocio.campoInvalido("apellido1", "Una persona jurídica no lleva apellidos.");
        }
        String huella = huellas.huella(AMBITO_NIF, nif);
        boolean repetido = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM donante WHERE entidad_id = :e AND nif_huella = :h
                   AND (CAST(:p AS UUID) IS NULL OR id <> :p))""")
                .param("e", entidad).param("h", huella).param("p", propio).query(Boolean.class).single();
        if (repetido) {
            throw new ExcepcionNegocio(CodigoError.NIF_REPETIDO, MENSAJE_NIF_REPETIDO);
        }
        String correo = limpia(d.correo());
        return new Normalizado(d.naturaleza(), d.nombre().strip(), apellido1, apellido2, nif, huella,
                limpia(d.domicilio()), limpia(d.codigoPostal()), limpia(d.localidad()),
                correo == null ? null : correo.toLowerCase(Locale.ROOT), limpia(d.nota()));
    }

    static String limpia(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }

    private static String recortar(String texto, int max) {
        String limpio = limpia(texto);
        return limpio == null || limpio.length() <= max ? limpio : limpio.substring(0, max);
    }
}

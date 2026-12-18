package es.mananta.tesoreria;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.cifrado.Cifrador;
import es.mananta.comun.cifrado.HuellaBusqueda;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.validacion.Identificadores;
import es.mananta.tesoreria.api.DatosProveedor;
import es.mananta.tesoreria.api.PaginaProveedores;
import es.mananta.tesoreria.api.ProveedorVista;
import es.mananta.tesoreria.api.TipoMovimiento;

/**
 * Proveedores de la entidad activa (S34). NIF, teléfono e IBAN se guardan cifrados; el NIF no se repite dentro de la
 * entidad (huella). Un proveedor no se borra: se archiva, y sus facturas siguen ahí.
 */
@Service
public class ProveedoresService {

    static final int TAMANO_PAGINA = 50;
    private static final String AMBITO_NIF = "nif-proveedor";

    private final JdbcClient jdbc;
    private final Cifrador cifrador;
    private final HuellaBusqueda huellas;
    private final CategoriasMovimientoService categorias;
    private final Auditor auditor;

    ProveedoresService(JdbcClient jdbc, Cifrador cifrador, HuellaBusqueda huellas, CategoriasMovimientoService categorias,
            Auditor auditor) {
        this.jdbc = jdbc;
        this.cifrador = cifrador;
        this.huellas = huellas;
        this.categorias = categorias;
        this.auditor = auditor;
    }

    /** Proveedor tal como lo usa una factura. */
    record Proveedor(UUID id, String nombre, UUID categoriaId, boolean archivado) {
    }

    Optional<Proveedor> buscar(UUID entidad, UUID id) {
        return jdbc.sql("SELECT id, nombre, categoria_id, archivado FROM proveedor WHERE entidad_id = :e AND id = :id")
                .param("e", entidad).param("id", id)
                .query((rs, n) -> new Proveedor(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class),
                        rs.getBoolean(4)))
                .optional();
    }

    private static final String SELECT = """
            SELECT p.id, p.nombre, p.nif_cifrado, p.correo, p.telefono_cifrado, p.iban_final, p.categoria_id,
                   c.nombre AS categoria, p.nota, p.archivado, p.version,
                   (SELECT count(*) FROM factura_recibida f WHERE f.entidad_id = p.entidad_id AND f.proveedor_id = p.id
                       AND f.estado = 'PENDIENTE') AS pendientes,
                   (SELECT COALESCE(SUM(f.importe), 0) FROM factura_recibida f WHERE f.entidad_id = p.entidad_id
                       AND f.proveedor_id = p.id AND f.estado = 'PENDIENTE') AS importe_pendiente
              FROM proveedor p
              LEFT JOIN categoria_movimiento c ON c.entidad_id = p.entidad_id AND c.id = p.categoria_id
            """;

    private ProveedorVista vista(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        String nif = rs.getString("nif_cifrado");
        String telefono = rs.getString("telefono_cifrado");
        String iban = rs.getString("iban_final");
        return new ProveedorVista(rs.getObject("id", UUID.class), rs.getString("nombre"),
                nif == null ? null : cifrador.descifrar(nif), rs.getString("correo"),
                telefono == null ? null : cifrador.descifrar(telefono), iban == null ? null : "**** " + iban,
                rs.getObject("categoria_id", UUID.class), rs.getString("categoria"), rs.getString("nota"),
                rs.getBoolean("archivado"), rs.getLong("pendientes"), rs.getBigDecimal("importe_pendiente"),
                rs.getLong("version"));
    }

    @Transactional(readOnly = true)
    public PaginaProveedores listar(String texto, boolean archivados, int pagina) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (pagina < 0) {
            throw ExcepcionNegocio.campoInvalido("pagina", "La página no puede ser negativa.");
        }
        StringBuilder donde = new StringBuilder(" WHERE p.entidad_id = :e");
        Map<String, Object> p = new HashMap<>();
        p.put("e", entidad);
        if (!archivados) {
            donde.append(" AND NOT p.archivado");
        }
        if (texto != null && !texto.isBlank()) {
            donde.append(" AND p.nombre ILIKE :q");
            p.put("q", "%" + texto.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        var cuenta = jdbc.sql("SELECT count(*) FROM proveedor p" + donde);
        p.forEach(cuenta::param);
        long total = cuenta.query(Long.class).single();
        var datos = jdbc.sql(SELECT + donde + " ORDER BY lower(p.nombre), p.id LIMIT :l OFFSET :o");
        p.forEach(datos::param);
        datos.param("l", TAMANO_PAGINA).param("o", (long) pagina * TAMANO_PAGINA);
        List<ProveedorVista> elementos = datos.query(this::vista).list();
        return new PaginaProveedores(elementos, pagina, TAMANO_PAGINA, total);
    }

    @Transactional(readOnly = true)
    public ProveedorVista detalle(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return leer(entidad, id);
    }

    private ProveedorVista leer(UUID entidad, UUID id) {
        return jdbc.sql(SELECT + " WHERE p.entidad_id = :e AND p.id = :id").param("e", entidad).param("id", id)
                .query(this::vista).optional().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    @Transactional
    public ProveedorVista crear(DatosProveedor datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Normalizado n = normalizar(entidad, datos, null);
        UUID id = UUID.randomUUID();
        String iban = iban(datos.iban());
        try {
            jdbc.sql("""
                    INSERT INTO proveedor (id, entidad_id, nombre, nif_cifrado, nif_huella, correo, telefono_cifrado,
                           iban_cifrado, iban_final, categoria_id, nota)
                    VALUES (:id, :e, :n, :nc, :nh, :c, :t, :ic, :if, :cat, :nota)""")
                    .param("id", id).param("e", entidad).param("n", n.nombre())
                    .param("nc", n.nif() == null ? null : cifrador.cifrar(n.nif())).param("nh", n.huella())
                    .param("c", n.correo()).param("t", n.telefono() == null ? null : cifrador.cifrar(n.telefono()))
                    .param("ic", iban == null ? null : cifrador.cifrar(iban))
                    .param("if", iban == null ? null : RemesasService.finalIban(iban))
                    .param("cat", n.categoria()).param("nota", limpia(datos.nota())).update();
        } catch (DuplicateKeyException e) {
            throw new ExcepcionNegocio(CodigoError.NIF_REPETIDO);
        }
        // Sin NIF, teléfono ni IBAN: la auditoría no guarda datos que se cifran.
        auditor.registrar("proveedor.crear", "proveedor", id, Map.of("nombre", n.nombre()));
        return leer(entidad, id);
    }

    @Transactional
    public ProveedorVista modificar(UUID id, DatosProveedor datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        long version = jdbc.sql("SELECT version FROM proveedor WHERE entidad_id = :e AND id = :id FOR UPDATE")
                .param("e", entidad).param("id", id).query(Long.class).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        if (datos.version() == null || datos.version() != version) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO,
                    "Otra persona ha cambiado este proveedor. Recarga la página y vuelve a intentarlo.");
        }
        Normalizado n = normalizar(entidad, datos, id);
        String iban = iban(datos.iban());
        boolean cambiaIban = iban != null || Boolean.TRUE.equals(datos.quitarIban());
        try {
            jdbc.sql("""
                    UPDATE proveedor SET nombre = :n, nif_cifrado = :nc, nif_huella = :nh, correo = :c,
                           telefono_cifrado = :t, categoria_id = :cat, nota = :nota, version = version + 1,
                           iban_cifrado = CASE WHEN :ci THEN :ic ELSE iban_cifrado END,
                           iban_final = CASE WHEN :ci THEN :if ELSE iban_final END
                     WHERE entidad_id = :e AND id = :id""")
                    .param("n", n.nombre()).param("nc", n.nif() == null ? null : cifrador.cifrar(n.nif()))
                    .param("nh", n.huella()).param("c", n.correo())
                    .param("t", n.telefono() == null ? null : cifrador.cifrar(n.telefono())).param("cat", n.categoria())
                    .param("nota", limpia(datos.nota())).param("ci", cambiaIban)
                    .param("ic", iban == null ? null : cifrador.cifrar(iban))
                    .param("if", iban == null ? null : RemesasService.finalIban(iban))
                    .param("e", entidad).param("id", id).update();
        } catch (DuplicateKeyException e) {
            throw new ExcepcionNegocio(CodigoError.NIF_REPETIDO);
        }
        auditor.registrar("proveedor.modificar", "proveedor", id, Map.of("nombre", n.nombre(), "iban_cambiado", cambiaIban));
        return leer(entidad, id);
    }

    @Transactional
    public ProveedorVista archivar(UUID id, boolean archivado) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        int filas = jdbc.sql("UPDATE proveedor SET archivado = :a, version = version + 1 WHERE entidad_id = :e AND id = :id")
                .param("a", archivado).param("e", entidad).param("id", id).update();
        if (filas == 0) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        auditor.registrar(archivado ? "proveedor.archivar" : "proveedor.recuperar", "proveedor", id, Map.of());
        return leer(entidad, id);
    }

    private record Normalizado(String nombre, String nif, String huella, String correo, String telefono, UUID categoria) {
    }

    private Normalizado normalizar(UUID entidad, DatosProveedor d, UUID propio) {
        String nombre = d.nombre().strip();
        String nif = Identificadores.normalizarDocumento(d.nif());
        String huella = nif == null ? null : huellas.huella(AMBITO_NIF, nif);
        if (huella != null) {
            boolean repetido = jdbc.sql("""
                    SELECT EXISTS (SELECT 1 FROM proveedor WHERE entidad_id = :e AND nif_huella = :h
                       AND (CAST(:p AS UUID) IS NULL OR id <> :p))""")
                    .param("e", entidad).param("h", huella).param("p", propio).query(Boolean.class).single();
            if (repetido) {
                throw new ExcepcionNegocio(CodigoError.NIF_REPETIDO);
            }
        }
        UUID categoria = null;
        if (d.categoriaId() != null) {
            categoria = categorias.buscar(entidad, d.categoriaId())
                    .filter(c -> !c.archivada() && c.tipo() == TipoMovimiento.GASTO)
                    .orElseThrow(() -> new ExcepcionNegocio(CodigoError.CATEGORIA_NO_VALIDA)).id();
        }
        String correo = limpia(d.correo());
        return new Normalizado(nombre, nif, huella, correo == null ? null : correo.toLowerCase(java.util.Locale.ROOT),
                limpia(d.telefono()), categoria);
    }

    private static String iban(String iban) {
        if (iban == null || iban.isBlank()) {
            return null;
        }
        return RemesasService.normalizarIban(Identificadores.normalizar(iban));
    }

    static String limpia(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }
}

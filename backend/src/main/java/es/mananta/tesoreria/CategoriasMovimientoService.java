package es.mananta.tesoreria;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.validacion.NombreCatalogo;
import es.mananta.tesoreria.api.CategoriaMovimientoVista;
import es.mananta.tesoreria.api.DatosCategoriaMovimiento;
import es.mananta.tesoreria.api.TipoMovimiento;

/**
 * Categorías de ingreso y de gasto del libro (S33). Las iniciales llevan un código orientativo del PGC de entidades
 * sin fines lucrativos (solo informativo, para la futura partida doble). Las de sistema (cuotas ordinarias,
 * extraordinarias, gastos de devolución, reservas y donativos) las usan los apuntes automáticos: se renombran pero no se archivan.
 */
@Service
public class CategoriasMovimientoService {

    /** Categorías de sistema: una por tipo de recibo. */
    static final String ORDINARIAS = "CUOTAS_ORDINARIAS";
    static final String EXTRAORDINARIAS = "CUOTAS_EXTRAORDINARIAS";
    static final String GASTOS_DEVOLUCION = "GASTOS_DEVOLUCION";
    static final String RESERVAS = "RESERVAS";
    static final String DONATIVOS = "DONATIVOS";

    private record Inicial(TipoMovimiento tipo, String clave, String pgc, String sistema) {
    }

    private static final List<Inicial> INICIALES = List.of(
            new Inicial(TipoMovimiento.INGRESO, "libro.categoria." + ORDINARIAS, "720", ORDINARIAS),
            new Inicial(TipoMovimiento.INGRESO, "libro.categoria." + EXTRAORDINARIAS, "720", EXTRAORDINARIAS),
            new Inicial(TipoMovimiento.INGRESO, "libro.categoria." + GASTOS_DEVOLUCION, "759", GASTOS_DEVOLUCION),
            new Inicial(TipoMovimiento.INGRESO, "libro.categoria." + RESERVAS, "752", RESERVAS),
            new Inicial(TipoMovimiento.INGRESO, "libro.categoria.ingreso.donativos", "723", DONATIVOS),
            new Inicial(TipoMovimiento.INGRESO, "libro.categoria.ingreso.subvenciones", "740", null),
            new Inicial(TipoMovimiento.INGRESO, "libro.categoria.ingreso.loterias", "705", null),
            new Inicial(TipoMovimiento.INGRESO, "libro.categoria.ingreso.otros", "759", null),
            new Inicial(TipoMovimiento.GASTO, "libro.categoria.gasto.cultos", "629", null),
            new Inicial(TipoMovimiento.GASTO, "libro.categoria.gasto.flores", "602", null),
            new Inicial(TipoMovimiento.GASTO, "libro.categoria.gasto.sede", "622", null),
            new Inicial(TipoMovimiento.GASTO, "libro.categoria.gasto.suministros", "628", null),
            new Inicial(TipoMovimiento.GASTO, "libro.categoria.gasto.seguros", "625", null),
            new Inicial(TipoMovimiento.GASTO, "libro.categoria.gasto.comisiones", "626", null),
            new Inicial(TipoMovimiento.GASTO, "libro.categoria.gasto.material", "629", null),
            new Inicial(TipoMovimiento.GASTO, "libro.categoria.gasto.otros", "629", null));

    private final JdbcClient jdbc;
    private final Auditor auditor;

    CategoriasMovimientoService(JdbcClient jdbc, Auditor auditor) {
        this.jdbc = jdbc;
        this.auditor = auditor;
    }

    record Categoria(UUID id, TipoMovimiento tipo, String nombre, String codigoPgc, String sistema, boolean archivada,
            long version) {
    }

    private static final String COLUMNAS = """
            SELECT id, tipo, nombre, codigo_pgc, sistema, archivada, version FROM categoria_movimiento""";

    private static Categoria fila(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Categoria(rs.getObject("id", UUID.class), TipoMovimiento.valueOf(rs.getString("tipo")),
                rs.getString("nombre"), rs.getString("codigo_pgc"), rs.getString("sistema"), rs.getBoolean("archivada"),
                rs.getLong("version"));
    }

    /** Crea las categorías iniciales si la entidad aún no tiene ninguna (y las de sistema que falten). */
    void asegurarIniciales(UUID entidad) {
        long sistema = jdbc.sql("SELECT count(*) FROM categoria_movimiento WHERE entidad_id = :e AND sistema IS NOT NULL")
                .param("e", entidad).query(Long.class).single();
        if (sistema == INICIALES.stream().filter(i -> i.sistema() != null).count()) {
            return;
        }
        boolean alguna = jdbc.sql("SELECT EXISTS (SELECT 1 FROM categoria_movimiento WHERE entidad_id = :e)")
                .param("e", entidad).query(Boolean.class).single();
        int orden = 0;
        for (Inicial i : INICIALES) {
            orden++;
            if (alguna && i.sistema() == null) {
                continue;
            }
            int creadas = jdbc.sql("""
                    INSERT INTO categoria_movimiento (id, entidad_id, tipo, nombre, codigo_pgc, sistema, orden)
                    VALUES (:id, :e, :t, :n, :p, :s, :o) ON CONFLICT DO NOTHING""")
                    .param("id", UUID.randomUUID()).param("e", entidad).param("t", i.tipo().name())
                    .param("n", TextosTesoreria.texto(i.clave())).param("p", i.pgc()).param("s", i.sistema())
                    .param("o", orden).update();
            if (creadas == 0 && i.sistema() != null) {
                // Ya hay una categoría con ese nombre (p. ej. «Donativos» de antes de S41): pasa a ser la de sistema.
                jdbc.sql("""
                        UPDATE categoria_movimiento SET sistema = :s, archivada = false, version = version + 1
                         WHERE entidad_id = :e AND tipo = :t AND lower(nombre) = lower(:n) AND sistema IS NULL
                           AND NOT EXISTS (SELECT 1 FROM categoria_movimiento x WHERE x.entidad_id = :e AND x.sistema = :s)""")
                        .param("s", i.sistema()).param("e", entidad).param("t", i.tipo().name())
                        .param("n", TextosTesoreria.texto(i.clave())).update();
            }
        }
    }

    /** Id de la categoría de sistema (creándola si falta). */
    UUID deSistema(UUID entidad, String sistema) {
        asegurarIniciales(entidad);
        return jdbc.sql("SELECT id FROM categoria_movimiento WHERE entidad_id = :e AND sistema = :s")
                .param("e", entidad).param("s", sistema).query(UUID.class).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.CATEGORIA_NO_VALIDA, DONATIVOS.equals(sistema)
                        ? "Falta la categoría de los donativos: renombra la que tenga ese nombre y vuelve a intentarlo."
                        : "Falta la categoría de los cobros de recibos: renombra la que tenga ese nombre y vuelve a intentarlo."));
    }

    Optional<Categoria> buscar(UUID entidad, UUID id) {
        return jdbc.sql(COLUMNAS + " WHERE entidad_id = :e AND id = :id").param("e", entidad).param("id", id)
                .query(CategoriasMovimientoService::fila).optional();
    }

    @Transactional
    public List<CategoriaMovimientoVista> listar() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        asegurarIniciales(entidad);
        return jdbc.sql(COLUMNAS + " WHERE entidad_id = :e ORDER BY tipo DESC, archivada, orden, lower(nombre)")
                .param("e", entidad).query(CategoriasMovimientoService::fila).list().stream()
                .map(CategoriasMovimientoService::vista).toList();
    }

    @Transactional
    public CategoriaMovimientoVista crear(DatosCategoriaMovimiento datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        asegurarIniciales(entidad);
        if (datos.tipo() == null || datos.tipo() == TipoMovimiento.TRASPASO) {
            throw ExcepcionNegocio.campoInvalido("tipo", "Elige ingreso o gasto.");
        }
        String nombre = nombreLibre(entidad, datos.tipo(), datos.nombre(), null);
        UUID id = UUID.randomUUID();
        int orden = jdbc.sql("SELECT COALESCE(MAX(orden), 0) + 1 FROM categoria_movimiento WHERE entidad_id = :e")
                .param("e", entidad).query(Integer.class).single();
        jdbc.sql("""
                INSERT INTO categoria_movimiento (id, entidad_id, tipo, nombre, codigo_pgc, orden)
                VALUES (:id, :e, :t, :n, :p, :o)""")
                .param("id", id).param("e", entidad).param("t", datos.tipo().name()).param("n", nombre)
                .param("p", pgc(datos.codigoPgc())).param("o", orden).update();
        auditor.registrar("categoria_movimiento.crear", "categoria_movimiento", id, Map.of("nombre", nombre));
        return vista(buscar(entidad, id).orElseThrow());
    }

    @Transactional
    public CategoriaMovimientoVista modificar(UUID id, DatosCategoriaMovimiento datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Categoria c = bloquear(entidad, id);
        if (datos.version() == null || datos.version() != c.version()) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO,
                    "Otra persona ha cambiado esta categoría. Recarga la página y vuelve a intentarlo.");
        }
        String nombre = nombreLibre(entidad, c.tipo(), datos.nombre(), id);
        jdbc.sql("""
                UPDATE categoria_movimiento SET nombre = :n, codigo_pgc = :p, version = version + 1
                 WHERE entidad_id = :e AND id = :id""")
                .param("n", nombre).param("p", pgc(datos.codigoPgc())).param("e", entidad).param("id", id).update();
        auditor.registrar("categoria_movimiento.modificar", "categoria_movimiento", id,
                Map.of("antes", c.nombre(), "nombre", nombre));
        return vista(buscar(entidad, id).orElseThrow());
    }

    @Transactional
    public CategoriaMovimientoVista archivar(UUID id, boolean archivada) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Categoria c = bloquear(entidad, id);
        if (archivada && c.sistema() != null) {
            throw new ExcepcionNegocio(CodigoError.CATEGORIA_SISTEMA);
        }
        jdbc.sql("UPDATE categoria_movimiento SET archivada = :a, version = version + 1 WHERE entidad_id = :e AND id = :id")
                .param("a", archivada).param("e", entidad).param("id", id).update();
        auditor.registrar(archivada ? "categoria_movimiento.archivar" : "categoria_movimiento.recuperar",
                "categoria_movimiento", id, Map.of("nombre", c.nombre()));
        return vista(buscar(entidad, id).orElseThrow());
    }

    private Categoria bloquear(UUID entidad, UUID id) {
        return jdbc.sql(COLUMNAS + " WHERE entidad_id = :e AND id = :id FOR UPDATE").param("e", entidad).param("id", id)
                .query(CategoriasMovimientoService::fila).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private String nombreLibre(UUID entidad, TipoMovimiento tipo, String nombre, UUID excepto) {
        String limpio = NombreCatalogo.normalizar(nombre);
        if (limpio.length() > 80) {
            throw ExcepcionNegocio.campoInvalido("nombre", "El nombre tiene 80 caracteres como mucho.");
        }
        boolean repetido = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM categoria_movimiento WHERE entidad_id = :e AND tipo = :t
                   AND lower(nombre) = lower(:n) AND (CAST(:x AS UUID) IS NULL OR id <> :x))""")
                .param("e", entidad).param("t", tipo.name()).param("n", limpio).param("x", excepto)
                .query(Boolean.class).single();
        if (repetido) {
            throw new ExcepcionNegocio(CodigoError.NOMBRE_REPETIDO);
        }
        return limpio;
    }

    private static CategoriaMovimientoVista vista(Categoria c) {
        return new CategoriaMovimientoVista(c.id(), c.tipo(), c.nombre(), c.codigoPgc(), c.sistema() != null,
                c.archivada(), c.version());
    }

    private static String pgc(String codigo) {
        return codigo == null || codigo.isBlank() ? null : codigo.strip();
    }
}

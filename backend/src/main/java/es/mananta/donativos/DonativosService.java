package es.mananta.donativos;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.donativos.api.DatosDonativo;
import es.mananta.donativos.api.DonativoVista;
import es.mananta.donativos.api.EstadoDonativo;
import es.mananta.donativos.api.MedioDonativo;
import es.mananta.donativos.api.PaginaDonativos;
import es.mananta.donativos.api.TipoDonativo;
import es.mananta.tesoreria.DonativosLibroService;

/**
 * Donativos de la entidad activa (S41). Un donativo dinerario hace su apunte de ingreso en el libro (salvo que ya
 * estuviera apuntado a mano). No se editan: se anulan con motivo, y su apunte se rectifica.
 */
@Service
public class DonativosService {

    static final int TAMANO_PAGINA = 50;
    /** Primer año admitido en fechas y filtros. */
    static final int PRIMER_ANIO = 2000;
    /** Segundos en los que un donativo igual del mismo usuario se toma por un doble envío (E10). */
    static final int SEGUNDOS_DUPLICADO = 30;

    private final JdbcClient jdbc;
    private final DonantesService donantes;
    private final DonativosLibroService libro;
    private final Auditor auditor;

    DonativosService(JdbcClient jdbc, DonantesService donantes, DonativosLibroService libro, Auditor auditor) {
        this.jdbc = jdbc;
        this.donantes = donantes;
        this.libro = libro;
        this.auditor = auditor;
    }

    private static final String SELECT = """
            SELECT x.id, x.donante_id, d.nombre, d.apellido1, d.apellido2, x.fecha, x.tipo, x.importe, x.medio,
                   x.en_libro, x.descripcion, x.documento, x.concepto, x.estado, x.motivo, x.anulado
              FROM donativo x JOIN donante d ON d.entidad_id = x.entidad_id AND d.id = x.donante_id
            """;

    private static DonativoVista vista(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        String medio = rs.getString("medio");
        OffsetDateTime anulado = rs.getObject("anulado", OffsetDateTime.class);
        return new DonativoVista(rs.getObject("id", UUID.class), rs.getObject("donante_id", UUID.class),
                DonantesService.nombreCompleto(rs.getString("nombre"), rs.getString("apellido1"),
                        rs.getString("apellido2")),
                rs.getObject("fecha", LocalDate.class), TipoDonativo.valueOf(rs.getString("tipo")),
                rs.getBigDecimal("importe"), medio == null ? null : MedioDonativo.valueOf(medio),
                rs.getBoolean("en_libro"), rs.getString("descripcion"), rs.getString("documento"),
                rs.getString("concepto"), EstadoDonativo.valueOf(rs.getString("estado")), rs.getString("motivo"),
                anulado == null ? null : anulado.toInstant());
    }

    @Transactional(readOnly = true)
    public PaginaDonativos listar(Integer anio, UUID donante, int pagina) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (pagina < 0) {
            throw ExcepcionNegocio.campoInvalido("pagina", "La página no puede ser negativa.");
        }
        StringBuilder donde = new StringBuilder(" WHERE x.entidad_id = :e");
        Map<String, Object> p = new HashMap<>();
        p.put("e", entidad);
        if (anio != null) {
            comprobarAnio(anio);
            donde.append(" AND x.fecha BETWEEN :ini AND :fin");
            p.put("ini", LocalDate.of(anio, 1, 1));
            p.put("fin", LocalDate.of(anio, 12, 31));
        }
        if (donante != null) {
            donde.append(" AND x.donante_id = :d");
            p.put("d", donante);
        }
        var cuenta = jdbc.sql("SELECT count(*), COALESCE(SUM(x.importe) FILTER (WHERE x.estado = 'VIGENTE'), 0)"
                + " FROM donativo x" + donde);
        p.forEach(cuenta::param);
        record Totales(long numero, BigDecimal importe) {
        }
        Totales t = cuenta.query((rs, n) -> new Totales(rs.getLong(1), rs.getBigDecimal(2))).single();
        var datos = jdbc.sql(SELECT + donde + " ORDER BY x.fecha DESC, x.creado DESC, x.id LIMIT :l OFFSET :o");
        p.forEach(datos::param);
        datos.param("l", TAMANO_PAGINA).param("o", (long) pagina * TAMANO_PAGINA);
        List<DonativoVista> elementos = datos.query(DonativosService::vista).list();
        return new PaginaDonativos(elementos, pagina, TAMANO_PAGINA, t.numero(), t.importe());
    }

    static void comprobarAnio(int anio) {
        if (anio < PRIMER_ANIO || anio > 2100) {
            throw ExcepcionNegocio.campoInvalido("anio", "Año no válido.");
        }
    }

    private DonativoVista leer(UUID entidad, UUID id) {
        return jdbc.sql(SELECT + " WHERE x.entidad_id = :e AND x.id = :id").param("e", entidad).param("id", id)
                .query(DonativosService::vista).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    @Transactional
    public DonativoVista registrar(DatosDonativo datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        DonantesService.Donante donante = donantes.buscar(entidad, datos.donanteId()).filter(d -> !d.archivado())
                .orElseThrow(() -> ExcepcionNegocio.campoInvalido("donanteId", "Elige un donante de la lista."));
        LocalDate hoy = libro.hoy();
        if (datos.fecha().isAfter(hoy)) {
            throw ExcepcionNegocio.campoInvalido("fecha", "La fecha no puede ser futura.");
        }
        if (datos.fecha().getYear() < PRIMER_ANIO) {
            throw ExcepcionNegocio.campoInvalido("fecha", "Fecha no válida.");
        }
        boolean dinerario = datos.tipo() == TipoDonativo.DINERARIO;
        String descripcion = DonantesService.limpia(datos.descripcion());
        String documento = DonantesService.limpia(datos.documento());
        boolean apuntar = false;
        if (dinerario) {
            if (datos.medio() == null) {
                throw ExcepcionNegocio.campoInvalido("medio", "Indica si llegó en efectivo o por transferencia.");
            }
            if (descripcion != null || documento != null) {
                throw ExcepcionNegocio.campoInvalido("descripcion",
                        "La descripción del bien y el documento solo van en los donativos en especie.");
            }
            apuntar = !Boolean.TRUE.equals(datos.yaEnLibro());
        } else {
            if (datos.medio() != null) {
                throw ExcepcionNegocio.campoInvalido("medio", "Un donativo en especie no lleva medio de pago.");
            }
            if (descripcion == null) {
                throw ExcepcionNegocio.campoInvalido("descripcion", "Describe el bien donado.");
            }
        }
        UUID usuario = ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
        boolean declarado = comprobarDeclarado(entidad, datos.fecha(), Boolean.TRUE.equals(datos.confirmarDeclarado()));
        // Serializa los registros del mismo donante para detectar el doble envío (doble clic o reintento).
        jdbc.sql("SELECT id FROM donante WHERE entidad_id = :e AND id = :d FOR UPDATE").param("e", entidad)
                .param("d", donante.id()).query(UUID.class).single();
        boolean repetido = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM donativo WHERE entidad_id = :e AND donante_id = :d AND fecha = :f
                   AND tipo = :t AND importe = :i AND estado = 'VIGENTE' AND creado_por = :u
                   AND creado > clock_timestamp() - make_interval(secs => :s))""")
                .param("e", entidad).param("d", donante.id()).param("f", datos.fecha()).param("t", datos.tipo().name())
                .param("i", datos.importe()).param("u", usuario).param("s", SEGUNDOS_DUPLICADO)
                .query(Boolean.class).single();
        if (repetido) {
            throw new ExcepcionNegocio(CodigoError.DONATIVO_DUPLICADO);
        }
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO donativo (id, entidad_id, donante_id, fecha, tipo, importe, medio, en_libro, descripcion,
                       documento, concepto, creado_por)
                VALUES (:id, :e, :d, :f, :t, :i, :m, :l, :desc, :doc, :c, :u)""")
                .param("id", id).param("e", entidad).param("d", donante.id()).param("f", datos.fecha())
                .param("t", datos.tipo().name()).param("i", datos.importe())
                .param("m", datos.medio() == null ? null : datos.medio().name()).param("l", apuntar)
                .param("desc", descripcion).param("doc", documento)
                .param("c", DonantesService.limpia(datos.concepto())).param("u", usuario).update();
        if (apuntar) {
            libro.apuntar(id, datos.fecha(), datos.medio() == MedioDonativo.EFECTIVO, datos.importe(),
                    donante.nombreCompleto());
        }
        Map<String, Object> detalle = new HashMap<>(Map.of("donante", donante.id(), "tipo", datos.tipo().name(),
                "importe", datos.importe().toPlainString(), "fecha", datos.fecha().toString(), "libro", apuntar));
        if (declarado) {
            detalle.put("anio_declarado", true);
        }
        auditor.registrar("donativo.registrar", "donativo", id, detalle);
        return leer(entidad, id);
    }

    /** Anula un donativo con motivo; si tenía apunte en el libro, lo rectifica hoy. {@code 409 donativo_anulado}. */
    @Transactional
    public DonativoVista anular(UUID id, String motivo, boolean confirmarDeclarado) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        record Actual(String estado, LocalDate fecha) {
        }
        Actual actual = jdbc.sql("SELECT estado, fecha FROM donativo WHERE entidad_id = :e AND id = :id FOR UPDATE")
                .param("e", entidad).param("id", id)
                .query((rs, n) -> new Actual(rs.getString("estado"), rs.getObject("fecha", LocalDate.class)))
                .optional().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        if (EstadoDonativo.ANULADO.name().equals(actual.estado())) {
            throw new ExcepcionNegocio(CodigoError.DONATIVO_ANULADO);
        }
        boolean declarado = comprobarDeclarado(entidad, actual.fecha(), confirmarDeclarado);
        String limpio = motivo.strip();
        UUID usuario = ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
        jdbc.sql("""
                UPDATE donativo SET estado = 'ANULADO', anulado = now(), anulado_por = :u, motivo = :m,
                       version = version + 1
                 WHERE entidad_id = :e AND id = :id""")
                .param("u", usuario).param("m", limpio).param("e", entidad).param("id", id).update();
        DonativoVista d = leer(entidad, id);
        libro.rectificar(id, d.donante(), limpio);
        Map<String, Object> detalle = new HashMap<>(Map.of("motivo", limpio));
        if (declarado) {
            detalle.put("anio_declarado", true);
        }
        auditor.registrar("donativo.anular", "donativo", id, detalle);
        return d;
    }

    /**
     * Si el modelo 182 del año de {@code fecha} ya se generó, exige confirmación ({@code 409 anio_declarado}): el
     * cambio obliga a presentar una sustitutiva. Devuelve si el año estaba declarado.
     */
    private boolean comprobarDeclarado(UUID entidad, LocalDate fecha, boolean confirmado) {
        boolean declarado = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM modelo182_generacion WHERE entidad_id = :e AND anio = :a)""")
                .param("e", entidad).param("a", fecha.getYear()).query(Boolean.class).single();
        if (declarado && !confirmado) {
            throw new ExcepcionNegocio(CodigoError.ANIO_DECLARADO);
        }
        return declarado;
    }
}

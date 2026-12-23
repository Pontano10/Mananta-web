package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.CuotasCensoService;
import es.mananta.censo.api.EstadoHermano;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.tesoreria.api.DatosAnulacion;
import es.mananta.tesoreria.api.DatosCobro;
import es.mananta.tesoreria.api.DatosCobroAsistentes;
import es.mananta.tesoreria.api.DatosCobroConjunto;
import es.mananta.tesoreria.api.EstadoRecibo;
import es.mananta.tesoreria.api.MedioCobro;
import es.mananta.tesoreria.api.ResultadoCobro;

/**
 * Cobros manuales y anulaciones (S29). Cada operación bloquea las filas de los recibos afectados
 * ({@code FOR UPDATE}) y comprueba la versión que vio quien la pide: dos cobros a la vez del mismo recibo no
 * pueden dar un doble cobro. El estado lo calcula siempre este servicio.
 */
@Service
public class CobrosService {

    static final int MAX_CONJUNTO = 100;
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final JdbcClient jdbc;
    private final CuotasCensoService censo;
    private final Auditor auditor;
    private final LibroService libro;

    CobrosService(JdbcClient jdbc, CuotasCensoService censo, Auditor auditor, LibroService libro) {
        this.jdbc = jdbc;
        this.censo = censo;
        this.auditor = auditor;
        this.libro = libro;
    }

    private record Fila(UUID id, UUID pagador, BigDecimal importe, BigDecimal cobrado, EstadoRecibo estado,
            long version) {
        BigDecimal pendiente() {
            return importe.subtract(cobrado);
        }
    }

    // --- Cobrar -----------------------------------------------------------------------------------

    @Transactional
    public ResultadoCobro cobrar(UUID reciboId, DatosCobro datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        LocalDate fecha = fechaValida(datos.fecha());
        Fila r = bloquear(entidad, List.of(reciboId)).get(reciboId);
        if (r == null) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        comprobarVersion(r, datos.version());
        BigDecimal importe = datos.importe() == null ? r.pendiente() : datos.importe();
        BigDecimal cobrado = registrar(entidad, r, fecha, importe, datos.medio(), datos.nota(), null);
        auditor.registrar("recibo.cobrar", "recibo", reciboId,
                Map.of("importe", cobrado.toPlainString(), "medio", datos.medio().name()));
        return new ResultadoCobro(1, cobrado);
    }

    /** Cobra lo pendiente de varios recibos del mismo pagador, todos o ninguno. */
    @Transactional
    public ResultadoCobro cobrarConjunto(DatosCobroConjunto datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        LocalDate fecha = fechaValida(datos.fecha());
        Map<UUID, Long> versiones = new LinkedHashMap<>();
        datos.recibos().forEach(rv -> versiones.putIfAbsent(rv.id(), rv.version()));
        if (versiones.size() > MAX_CONJUNTO) {
            throw ExcepcionNegocio.campoInvalido("recibos", "Se pueden cobrar como máximo 100 recibos a la vez.");
        }
        Map<UUID, Fila> filas = bloquear(entidad, new ArrayList<>(versiones.keySet()));
        if (filas.size() != versiones.size()) {
            throw new ExcepcionNegocio(CodigoError.RECIBO_NO_ENCONTRADO);
        }
        Set<UUID> pagadores = new HashSet<>();
        filas.values().forEach(f -> pagadores.add(f.pagador()));
        if (pagadores.size() > 1) {
            throw new ExcepcionNegocio(CodigoError.PAGADORES_DISTINTOS);
        }
        for (Fila f : filas.values()) {
            comprobarVersion(f, versiones.get(f.id()));
        }
        UUID lote = UUID.randomUUID();
        BigDecimal total = BigDecimal.ZERO;
        for (Fila f : filas.values()) {
            total = total.add(registrar(entidad, f, fecha, f.pendiente(), datos.medio(), datos.nota(), lote));
        }
        auditor.registrar("recibo.cobro_conjunto", "recibo", lote,
                Map.of("recibos", filas.size(), "importe", total.toPlainString(), "medio", datos.medio().name()));
        return new ResultadoCobro(filas.size(), total);
    }

    /**
     * Cobra lo pendiente de los recibos de una cuota extraordinaria de los hermanos indicados (S49: quién pagó en
     * mano en el acto), aunque tengan pagadores distintos. Todos o ninguno; los ya cobrados se saltan, así que
     * repetirlo no cobra dos veces. Un hermano sin recibos en la cuota da {@code 422 hermano_no_encontrado}.
     */
    @Transactional
    public ResultadoCobro cobrarDeCuota(UUID cuotaExtraordinaria, DatosCobroAsistentes datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        LocalDate fecha = fechaValida(datos.fecha());
        boolean existe = jdbc.sql("SELECT EXISTS (SELECT 1 FROM cuota_extraordinaria WHERE entidad_id = :e AND id = :id)")
                .param("e", entidad).param("id", cuotaExtraordinaria).query(Boolean.class).single();
        if (!existe) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        Set<UUID> hermanos = new HashSet<>(datos.hermanos());
        record ReciboHermano(UUID recibo, UUID hermano) {
        }
        List<ReciboHermano> lista = jdbc.sql("""
                SELECT id, hermano_id FROM recibo
                 WHERE entidad_id = :e AND cuota_extraordinaria_id = :c AND hermano_id IN (:h)""")
                .param("e", entidad).param("c", cuotaExtraordinaria).param("h", hermanos)
                .query((rs, n) -> new ReciboHermano(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class))).list();
        if (!lista.stream().map(ReciboHermano::hermano).collect(java.util.stream.Collectors.toSet()).containsAll(hermanos)) {
            throw new ExcepcionNegocio(CodigoError.HERMANO_NO_ENCONTRADO);
        }
        Map<UUID, Fila> filas = bloquear(entidad, lista.stream().map(ReciboHermano::recibo).toList());
        UUID lote = UUID.randomUUID();
        BigDecimal total = BigDecimal.ZERO;
        int cobrados = 0;
        for (Fila f : filas.values()) {
            if (f.estado() == EstadoRecibo.COBRADO || f.estado() == EstadoRecibo.ANULADO) {
                continue;
            }
            total = total.add(registrar(entidad, f, fecha, f.pendiente(), datos.medio(), datos.nota(), lote));
            cobrados++;
        }
        auditor.registrar("cuota_extra.cobrar_asistentes", "cuota_extraordinaria", cuotaExtraordinaria,
                Map.of("hermanos", hermanos.size(), "recibos", cobrados, "importe", total.toPlainString(),
                        "medio", datos.medio().name()));
        return new ResultadoCobro(cobrados, total);
    }

    private BigDecimal registrar(UUID entidad, Fila r, LocalDate fecha, BigDecimal importe, MedioCobro medio,
            String nota, UUID lote) {

        if (r.estado() == EstadoRecibo.REMESADO) {
            throw new ExcepcionNegocio(CodigoError.RECIBO_EN_REMESA);
        }
        if (r.estado() != EstadoRecibo.PENDIENTE && r.estado() != EstadoRecibo.PARCIAL
                && r.estado() != EstadoRecibo.DEVUELTO) {
            throw new ExcepcionNegocio(CodigoError.RECIBO_NO_COBRABLE);
        }
        if (medio == MedioCobro.DOMICILIACION) {
            throw ExcepcionNegocio.campoInvalido("medio",
                    "Los cobros por domiciliación se registran al marcar la remesa como cargada.");
        }
        if (importe.scale() > 2 || importe.signum() <= 0) {
            throw ExcepcionNegocio.campoInvalido("importe", "El importe debe ser mayor que cero y con dos decimales como máximo.");
        }
        if (importe.compareTo(r.pendiente()) > 0) {
            throw new ExcepcionNegocio(CodigoError.IMPORTE_EXCEDE_PENDIENTE);
        }
        UUID usuario = usuario();
        UUID cobroId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO cobro (id, entidad_id, recibo_id, fecha, importe, medio, nota, lote_id, creado_por)
                VALUES (:id, :e, :r, :f, :i, :m, :n, :l, :u)""")
                .param("id", cobroId).param("e", entidad).param("r", r.id()).param("f", fecha)
                .param("i", importe).param("m", medio.name()).param("n", limpia(nota)).param("l", lote)
                .param("u", usuario).update();
        // Apunte en el libro (S33); con la fecha en un ejercicio cerrado, 409 y no se registra nada.
        libro.apuntarCobro(entidad, cobroId);
        recalcular(entidad, r.id(), r.importe(), r.cobrado().add(importe));
        return importe;
    }

    // --- Anulaciones ------------------------------------------------------------------------------

    @Transactional
    public ResultadoCobro anularCobro(UUID cobroId, DatosAnulacion datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        var cobro = jdbc.sql("SELECT recibo_id, importe, anulado, medio FROM cobro WHERE entidad_id = :e AND id = :id")
                .param("e", entidad).param("id", cobroId)
                .query((rs, n) -> new Object[] { rs.getObject(1, UUID.class), rs.getBigDecimal(2), rs.getObject(3),
                        rs.getString(4) })
                .optional().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        if (MedioCobro.DOMICILIACION.name().equals(cobro[3])) {
            // Anularlo a mano dejaría el recibo pendiente y la remesa siguiente lo volvería a cargar: se usa la
            // devolución, que deja el cargo y el recibo marcados.
            throw new ExcepcionNegocio(CodigoError.COBRO_DOMICILIADO);
        }
        UUID reciboId = (UUID) cobro[0];
        Fila r = bloquear(entidad, List.of(reciboId)).get(reciboId);
        int cambiados = jdbc.sql("""
                UPDATE cobro SET anulado = now(), anulado_por = :u, motivo_anulacion = :m
                 WHERE entidad_id = :e AND id = :id AND anulado IS NULL""")
                .param("u", usuario()).param("m", datos.motivo().strip()).param("e", entidad).param("id", cobroId)
                .update();
        if (cambiados == 0) {
            throw new ExcepcionNegocio(CodigoError.COBRO_YA_ANULADO);
        }
        BigDecimal importe = (BigDecimal) cobro[1];
        recalcular(entidad, reciboId, r.importe(), r.cobrado().subtract(importe));
        libro.rectificarCobros(entidad, List.of(cobroId), LocalDate.now(MADRID), datos.motivo().strip());
        auditor.registrar("recibo.cobro_anular", "cobro", cobroId, Map.of("importe", importe.toPlainString()));
        return new ResultadoCobro(1, importe);
    }

    @Transactional
    public ResultadoCobro anularRecibo(UUID reciboId, DatosAnulacion datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (datos.version() == null) {
            throw ExcepcionNegocio.campoInvalido("version", "Falta la versión del recibo.");
        }
        Fila r = bloquear(entidad, List.of(reciboId)).get(reciboId);
        if (r == null) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        comprobarVersion(r, datos.version());
        anular(entidad, r, datos.motivo().strip());
        auditor.registrar("recibo.anular", "recibo", reciboId, Map.of("importe", r.importe().toPlainString()));
        return new ResultadoCobro(1, r.importe());
    }

    /** Anula los recibos pendientes (sin cobros) de un hermano de baja. */
    @Transactional
    public ResultadoCobro anularPendientesDeBaja(UUID hermanoId, DatosAnulacion datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        var hermano = censo.hermanoParaCuota(hermanoId)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        if (hermano.estado() != EstadoHermano.BAJA) {
            throw new ExcepcionNegocio(CodigoError.HERMANO_NO_DE_BAJA);
        }
        List<UUID> ids = jdbc.sql("""
                SELECT id FROM recibo WHERE entidad_id = :e AND hermano_id = :h AND estado IN ('PENDIENTE', 'DEVUELTO')
                 ORDER BY id""").param("e", entidad).param("h", hermanoId).query(UUID.class).list();
        BigDecimal total = BigDecimal.ZERO;
        int n = 0;
        for (Fila r : bloquear(entidad, ids).values()) {
            if ((r.estado() == EstadoRecibo.PENDIENTE || r.estado() == EstadoRecibo.DEVUELTO)
                    && r.cobrado().signum() == 0) {
                anular(entidad, r, datos.motivo().strip());
                total = total.add(r.importe());
                n++;
            }
        }
        auditor.registrar("recibo.anular_baja", "hermano", hermanoId,
                Map.of("recibos", n, "importe", total.toPlainString()));
        return new ResultadoCobro(n, total);
    }

    /**
     * Anula un recibo si aún no tiene cobros ni está en una remesa (S37, al cancelar una reserva). Devuelve
     * {@code false}, sin error, si no se puede: entonces lo revisa Tesorería. Sin efecto si ya estaba anulado.
     */
    boolean anularSiSePuede(UUID entidad, UUID reciboId, String motivo) {
        Fila r = bloquear(entidad, List.of(reciboId)).get(reciboId);
        if (r == null) {
            return false;
        }
        if (r.estado() == EstadoRecibo.ANULADO) {
            return true;
        }
        try {
            anular(entidad, r, motivo);
        } catch (ExcepcionNegocio e) {
            return false;
        }
        auditor.registrar("recibo.anular", "recibo", reciboId, Map.of("importe", r.importe().toPlainString()));
        return true;
    }

    private void anular(UUID entidad, Fila r, String motivo) {
        if (r.estado() == EstadoRecibo.ANULADO) {
            throw new ExcepcionNegocio(CodigoError.RECIBO_YA_ANULADO);
        }
        if (r.estado() == EstadoRecibo.REMESADO) {
            throw new ExcepcionNegocio(CodigoError.RECIBO_EN_REMESA);
        }
        boolean cobrosVigentes = r.cobrado().signum() > 0 || jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM cobro WHERE entidad_id = :e AND recibo_id = :r AND anulado IS NULL)""")
                .param("e", entidad).param("r", r.id()).query(Boolean.class).single();
        if (cobrosVigentes) {
            throw new ExcepcionNegocio(CodigoError.RECIBO_CON_COBROS);
        }
        jdbc.sql("""
                UPDATE recibo SET estado = 'ANULADO', anulado = now(), anulado_por = :u, motivo_anulacion = :m,
                       devuelto_desde = NULL, version = version + 1 WHERE entidad_id = :e AND id = :id""")
                .param("u", usuario()).param("m", motivo).param("e", entidad).param("id", r.id()).update();
    }

    // --- Auxiliares -------------------------------------------------------------------------------

    /** Sin nada cobrado, un recibo con una devolución sin resolver vuelve a DEVUELTO, no a PENDIENTE. */
    private void recalcular(UUID entidad, UUID reciboId, BigDecimal importe, BigDecimal cobrado) {
        EstadoRecibo estado = cobrado.compareTo(importe) >= 0 ? EstadoRecibo.COBRADO : EstadoRecibo.PARCIAL;
        jdbc.sql("""
                UPDATE recibo SET importe_cobrado = :c, version = version + 1,
                       estado = CASE WHEN CAST(:c AS NUMERIC) = 0 THEN CASE WHEN devuelto_desde IS NULL THEN 'PENDIENTE' ELSE 'DEVUELTO' END
                                     ELSE :s END
                 WHERE entidad_id = :e AND id = :id""")
                .param("c", cobrado).param("s", estado.name()).param("e", entidad).param("id", reciboId).update();
    }

    /** Lee y bloquea los recibos de la entidad activa (en orden de id, para no cruzar bloqueos). */
    private Map<UUID, Fila> bloquear(UUID entidad, List<UUID> ids) {
        Map<UUID, Fila> filas = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return filas;
        }
        jdbc.sql("""
                SELECT id, pagador_id, importe, importe_cobrado, estado, version FROM recibo
                 WHERE entidad_id = :e AND id IN (:ids) ORDER BY id FOR UPDATE""")
                .param("e", entidad).param("ids", ids)
                .query((rs, n) -> new Fila(rs.getObject("id", UUID.class), rs.getObject("pagador_id", UUID.class),
                        rs.getBigDecimal("importe"), rs.getBigDecimal("importe_cobrado"),
                        EstadoRecibo.valueOf(rs.getString("estado")), rs.getLong("version")))
                .list().forEach(f -> filas.put(f.id(), f));
        return filas;
    }

    private static void comprobarVersion(Fila r, Long version) {
        if (version == null || r.version() != version) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO,
                    "Otra persona ha cambiado este recibo. Recarga la página y vuelve a intentarlo.");
        }
    }

    private static LocalDate fechaValida(LocalDate fecha) {
        LocalDate hoy = LocalDate.now(MADRID);
        LocalDate f = fecha == null ? hoy : fecha;
        if (f.isAfter(hoy) || f.isBefore(LocalDate.of(hoy.getYear() - 1, 1, 1))) {
            throw new ExcepcionNegocio(CodigoError.FECHA_NO_VALIDA);
        }
        return f;
    }

    private static String limpia(String nota) {
        return nota == null || nota.isBlank() ? null : nota.strip();
    }

    private static UUID usuario() {
        return ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
    }
}

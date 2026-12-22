package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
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
import es.mananta.tesoreria.api.DatosMovimiento;
import es.mananta.tesoreria.api.MedioCobro;
import es.mananta.tesoreria.api.MovimientoVista;
import es.mananta.tesoreria.api.OrigenMovimiento;
import es.mananta.tesoreria.api.PaginaMovimientos;
import es.mananta.tesoreria.api.TipoMovimiento;
import es.mananta.tesoreria.api.UsoCuenta;

/**
 * Libro de ingresos y gastos (S33): movimientos manuales y traspasos, y los apuntes automáticos de los cobros.
 * <ul>
 * <li>Cobro en efectivo o por transferencia → un ingreso en la cuenta de ese uso.</li>
 * <li>Remesa cargada → un ingreso por categoría (ordinarias, extraordinarias, gastos de devolución) en la cuenta del
 * banco, con la fecha de cobro: el banco abona una sola partida.</li>
 * <li>Cobro anulado o devuelto → una rectificación negativa con la fecha de la anulación; el apunte original no se
 * toca, así que un ejercicio cerrado nunca cambia.</li>
 * </ul>
 * Los apuntes automáticos se escriben en la misma transacción que el cobro y son idempotentes (índices únicos).
 */
@Service
public class LibroService {

    static final int TAMANO_PAGINA = 50;

    private final JdbcClient jdbc;
    private final EjerciciosContablesService ejercicios;
    private final CuentasTesoreriaService cuentas;
    private final CategoriasMovimientoService categorias;
    private final Auditor auditor;

    LibroService(JdbcClient jdbc, EjerciciosContablesService ejercicios, CuentasTesoreriaService cuentas,
            CategoriasMovimientoService categorias, Auditor auditor) {
        this.jdbc = jdbc;
        this.ejercicios = ejercicios;
        this.cuentas = cuentas;
        this.categorias = categorias;
        this.auditor = auditor;
    }

    // --- Apuntes automáticos ----------------------------------------------------------------------

    private static String sistemaDe(String tipoRecibo) {
        return switch (tipoRecibo) {
            case "EXTRAORDINARIA" -> CategoriasMovimientoService.EXTRAORDINARIAS;
            case "GASTOS_DEVOLUCION" -> CategoriasMovimientoService.GASTOS_DEVOLUCION;
            case "RESERVA" -> CategoriasMovimientoService.RESERVAS;
            default -> CategoriasMovimientoService.ORDINARIAS;
        };
    }

    /** Apunta un cobro manual (efectivo o transferencia). {@code 409 ejercicio_cerrado} si su fecha cae en uno cerrado. */
    void apuntarCobro(UUID entidad, UUID cobroId) {
        record Cobro(LocalDate fecha, BigDecimal importe, MedioCobro medio, String tipoRecibo, String recibo) {
        }
        Cobro c = jdbc.sql("""
                SELECT c.fecha, c.importe, c.medio, r.tipo, r.ejercicio || '/' || lpad(r.numero::text, 6, '0')
                  FROM cobro c JOIN recibo r ON r.entidad_id = c.entidad_id AND r.id = c.recibo_id
                 WHERE c.entidad_id = :e AND c.id = :id""")
                .param("e", entidad).param("id", cobroId)
                .query((rs, n) -> new Cobro(rs.getObject(1, LocalDate.class), rs.getBigDecimal(2),
                        MedioCobro.valueOf(rs.getString(3)), rs.getString(4), rs.getString(5)))
                .single();
        int ejercicio = ejercicios.exigirAbierto(entidad, c.fecha());
        UUID cuenta = cuentas.paraUso(entidad, c.medio() == MedioCobro.EFECTIVO ? UsoCuenta.EFECTIVO : UsoCuenta.BANCO).id();
        cuentas.cubrirEjercicio(entidad, cuenta, ejercicio);
        UUID categoria = categorias.deSistema(entidad, sistemaDe(c.tipoRecibo()));
        String concepto = TextosTesoreria.texto("libro.concepto.cobro", c.recibo(),
                TextosTesoreria.texto("libro.medio." + c.medio().name()));
        jdbc.sql("""
                INSERT INTO movimiento (id, entidad_id, ejercicio, fecha, tipo, cuenta_id, categoria_id, importe, concepto,
                       origen, cobro_id, creado_por)
                VALUES (:id, :e, :j, :f, 'INGRESO', :c, :cat, :i, :con, 'COBRO', :cobro, :u) ON CONFLICT DO NOTHING""")
                .param("id", UUID.randomUUID()).param("e", entidad).param("j", ejercicio).param("f", c.fecha())
                .param("c", cuenta).param("cat", categoria).param("i", c.importe()).param("con", recortar(concepto, 200))
                .param("cobro", cobroId).param("u", usuario()).update();
    }

    /** Apunta una remesa cargada: un ingreso por categoría con la suma de sus cobros por domiciliación. */
    void apuntarRemesa(UUID entidad, UUID remesaId, String referencia, LocalDate fechaCobro) {
        // Si la remesa se carga después de cerrar el ejercicio de su fecha de cobro, se apunta hoy.
        LocalDate fecha = ejercicios.fechaApunte(entidad, fechaCobro);
        int ejercicio = ejercicios.exigirAbierto(entidad, fecha);
        UUID cuenta = cuentas.paraUso(entidad, UsoCuenta.BANCO).id();
        cuentas.cubrirEjercicio(entidad, cuenta, ejercicio);
        Map<String, BigDecimal> porTipo = new HashMap<>();
        jdbc.sql("""
                SELECT r.tipo, SUM(c.importe) FROM cobro c JOIN recibo r ON r.entidad_id = c.entidad_id AND r.id = c.recibo_id
                 WHERE c.entidad_id = :e AND c.remesa_id = :rm AND c.medio = 'DOMICILIACION' AND c.anulado IS NULL
                 GROUP BY r.tipo""")
                .param("e", entidad).param("rm", remesaId)
                .query((rs, n) -> Map.entry(sistemaDe(rs.getString(1)), rs.getBigDecimal(2))).list()
                .forEach(e -> porTipo.merge(e.getKey(), e.getValue(), BigDecimal::add));
        UUID usuario = usuario();
        for (var e : porTipo.entrySet()) {
            UUID categoria = categorias.deSistema(entidad, e.getKey());
            String nombre = categorias.buscar(entidad, categoria).map(CategoriasMovimientoService.Categoria::nombre)
                    .orElse("");
            jdbc.sql("""
                    INSERT INTO movimiento (id, entidad_id, ejercicio, fecha, tipo, cuenta_id, categoria_id, importe,
                           concepto, origen, remesa_id, creado_por)
                    VALUES (:id, :e, :j, :f, 'INGRESO', :c, :cat, :i, :con, 'REMESA', :rm, :u) ON CONFLICT DO NOTHING""")
                    .param("id", UUID.randomUUID()).param("e", entidad).param("j", ejercicio).param("f", fecha)
                    .param("c", cuenta).param("cat", categoria).param("i", e.getValue())
                    .param("con", recortar(conFechaReal(TextosTesoreria.texto("libro.concepto.remesa", referencia, nombre),
                            fechaCobro, fecha), 200))
                    .param("rm", remesaId).param("u", usuario).update();
        }
    }

    /**
     * Deshace en el libro los cobros anulados o devueltos con un apunte negativo por cobro, en la misma cuenta y
     * categoría que su apunte original y con la fecha dada. Un cobro sin apunte (anterior a S33) no deja rastro.
     */
    void rectificarCobros(UUID entidad, List<UUID> cobroIds, LocalDate fechaHecho, String motivo) {
        if (cobroIds.isEmpty()) {
            return;
        }
        record Original(UUID cobro, UUID movimiento, UUID cuenta, UUID categoria, BigDecimal importe, String recibo) {
        }
        List<Original> originales = jdbc.sql("""
                SELECT c.id, m.id, m.cuenta_id, m.categoria_id, c.importe,
                       r.ejercicio || '/' || lpad(r.numero::text, 6, '0')
                  FROM cobro c
                  JOIN recibo r ON r.entidad_id = c.entidad_id AND r.id = c.recibo_id
                  JOIN categoria_movimiento cat ON cat.entidad_id = c.entidad_id AND cat.sistema =
                       CASE r.tipo WHEN 'EXTRAORDINARIA' THEN 'CUOTAS_EXTRAORDINARIAS'
                                   WHEN 'GASTOS_DEVOLUCION' THEN 'GASTOS_DEVOLUCION'
                                   WHEN 'RESERVA' THEN 'RESERVAS' ELSE 'CUOTAS_ORDINARIAS' END
                  JOIN movimiento m ON m.entidad_id = c.entidad_id
                       AND ((m.origen = 'COBRO' AND m.cobro_id = c.id)
                         OR (m.origen = 'REMESA' AND m.remesa_id = c.remesa_id AND m.categoria_id = cat.id))
                 WHERE c.entidad_id = :e AND c.id IN (:ids)
                   AND NOT EXISTS (SELECT 1 FROM movimiento x WHERE x.entidad_id = c.entidad_id
                       AND x.origen = 'RECTIFICACION' AND x.cobro_id = c.id)
                 ORDER BY c.id""")
                .param("e", entidad).param("ids", cobroIds)
                .query((rs, n) -> new Original(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getObject(4, UUID.class), rs.getBigDecimal(5), rs.getString(6)))
                .list();
        if (originales.isEmpty()) {
            return;
        }
        // Una devolución que llega con el ejercicio de su fecha ya cerrado se apunta hoy (como anular un cobro).
        LocalDate fecha = ejercicios.fechaApunte(entidad, fechaHecho);
        int ejercicio = ejercicios.exigirAbierto(entidad, fecha);
        UUID usuario = usuario();
        for (Original o : originales) {
            jdbc.sql("""
                    INSERT INTO movimiento (id, entidad_id, ejercicio, fecha, tipo, cuenta_id, categoria_id, importe,
                           concepto, origen, cobro_id, rectifica_id, creado_por)
                    VALUES (:id, :e, :j, :f, 'INGRESO', :c, :cat, :i, :con, 'RECTIFICACION', :cobro, :m, :u)
                    ON CONFLICT DO NOTHING""")
                    .param("id", UUID.randomUUID()).param("e", entidad).param("j", ejercicio).param("f", fecha)
                    .param("c", o.cuenta()).param("cat", o.categoria()).param("i", o.importe().negate())
                    .param("con", recortar(conFechaReal(TextosTesoreria.texto("libro.concepto.rectificacion",
                            o.recibo(), motivo == null ? "" : motivo), fechaHecho, fecha), 200))
                    .param("cobro", o.cobro()).param("m", o.movimiento()).param("u", usuario).update();
        }
    }

    /** Si el apunte no lleva la fecha del hecho (su ejercicio estaba cerrado), el concepto la dice. */
    private static String conFechaReal(String concepto, LocalDate real, LocalDate apunte) {
        return real.equals(apunte) ? concepto
                : TextosTesoreria.texto("libro.concepto.fecha_real", concepto, TextosTesoreria.fecha(real));
    }

    /**
     * Apunta el pago de una factura (S34): un gasto con su importe y categoría en la cuenta del pago. Exactamente uno
     * por pago (índice único). El ejercicio de la fecha ya lo ha comprobado quien paga.
     */
    void apuntarPagoFactura(UUID entidad, UUID pagoId, int ejercicio, LocalDate fecha, UUID cuenta, UUID categoria,
            BigDecimal importe, String numero, String proveedor) {
        jdbc.sql("""
                INSERT INTO movimiento (id, entidad_id, ejercicio, fecha, tipo, cuenta_id, categoria_id, importe, concepto,
                       origen, pago_factura_id, creado_por)
                VALUES (:id, :e, :j, :f, 'GASTO', :c, :cat, :i, :con, 'FACTURA', :p, :u)""")
                .param("id", UUID.randomUUID()).param("e", entidad).param("j", ejercicio).param("f", fecha)
                .param("c", cuenta).param("cat", categoria).param("i", importe)
                .param("con", recortar(TextosTesoreria.texto("libro.concepto.factura", numero, proveedor), 200))
                .param("p", pagoId).param("u", usuario()).update();
    }

    /**
     * Deshace en el libro el pago de una factura con un gasto negativo en la misma cuenta y categoría, con la fecha
     * dada (hoy, en el ejercicio abierto). El gasto original no se toca. Idempotente.
     */
    void rectificarPagoFactura(UUID entidad, UUID pagoId, LocalDate fecha, String numero, String motivo) {
        record Original(UUID movimiento, UUID cuenta, UUID categoria, BigDecimal importe) {
        }
        var original = jdbc.sql("""
                SELECT m.id, m.cuenta_id, m.categoria_id, m.importe FROM movimiento m
                 WHERE m.entidad_id = :e AND m.origen = 'FACTURA' AND m.pago_factura_id = :p
                   AND NOT EXISTS (SELECT 1 FROM movimiento x WHERE x.entidad_id = m.entidad_id
                       AND x.origen = 'RECTIFICACION' AND x.pago_factura_id = m.pago_factura_id)""")
                .param("e", entidad).param("p", pagoId)
                .query((rs, n) -> new Original(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getBigDecimal(4)))
                .optional();
        if (original.isEmpty()) {
            return;
        }
        Original o = original.get();
        int ejercicio = ejercicios.exigirAbierto(entidad, fecha);
        jdbc.sql("""
                INSERT INTO movimiento (id, entidad_id, ejercicio, fecha, tipo, cuenta_id, categoria_id, importe, concepto,
                       origen, pago_factura_id, rectifica_id, creado_por)
                VALUES (:id, :e, :j, :f, 'GASTO', :c, :cat, :i, :con, 'RECTIFICACION', :p, :m, :u) ON CONFLICT DO NOTHING""")
                .param("id", UUID.randomUUID()).param("e", entidad).param("j", ejercicio).param("f", fecha)
                .param("c", o.cuenta()).param("cat", o.categoria()).param("i", o.importe().negate())
                .param("con", recortar(TextosTesoreria.texto("libro.concepto.rectificacion_factura", numero,
                        motivo == null ? "" : motivo), 200))
                .param("p", pagoId).param("m", o.movimiento()).param("u", usuario()).update();
    }

    /**
     * Apunta un donativo dinerario (S41): un ingreso en la categoría de sistema «Donativos», en la cuenta de efectivo o
     * de banco según el medio. Exactamente uno por donativo. {@code 409 ejercicio_cerrado} si la fecha cae en uno
     * cerrado.
     */
    void apuntarDonativo(UUID entidad, UUID donativoId, LocalDate fecha, boolean efectivo, BigDecimal importe,
            String donante) {
        int ejercicio = ejercicios.exigirAbierto(entidad, fecha);
        UUID cuenta = cuentas.paraUso(entidad, efectivo ? UsoCuenta.EFECTIVO : UsoCuenta.BANCO).id();
        cuentas.cubrirEjercicio(entidad, cuenta, ejercicio);
        UUID categoria = categorias.deSistema(entidad, CategoriasMovimientoService.DONATIVOS);
        jdbc.sql("""
                INSERT INTO movimiento (id, entidad_id, ejercicio, fecha, tipo, cuenta_id, categoria_id, importe, concepto,
                       origen, donativo_id, creado_por)
                VALUES (:id, :e, :j, :f, 'INGRESO', :c, :cat, :i, :con, 'DONATIVO', :d, :u) ON CONFLICT DO NOTHING""")
                .param("id", UUID.randomUUID()).param("e", entidad).param("j", ejercicio).param("f", fecha)
                .param("c", cuenta).param("cat", categoria).param("i", importe)
                .param("con", recortar(TextosTesoreria.texto("libro.concepto.donativo", donante), 200))
                .param("d", donativoId).param("u", usuario()).update();
    }

    /**
     * Deshace en el libro un donativo anulado con un ingreso negativo en la misma cuenta y categoría, con la fecha dada
     * (hoy, en el ejercicio abierto). El ingreso original no se toca. Idempotente; sin apunte, no hace nada.
     */
    void rectificarDonativo(UUID entidad, UUID donativoId, LocalDate fecha, String donante, String motivo) {
        record Original(UUID movimiento, UUID cuenta, UUID categoria, BigDecimal importe) {
        }
        var original = jdbc.sql("""
                SELECT m.id, m.cuenta_id, m.categoria_id, m.importe FROM movimiento m
                 WHERE m.entidad_id = :e AND m.origen = 'DONATIVO' AND m.donativo_id = :d
                   AND NOT EXISTS (SELECT 1 FROM movimiento x WHERE x.entidad_id = m.entidad_id
                       AND x.origen = 'RECTIFICACION' AND x.donativo_id = m.donativo_id)""")
                .param("e", entidad).param("d", donativoId)
                .query((rs, n) -> new Original(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getBigDecimal(4)))
                .optional();
        if (original.isEmpty()) {
            return;
        }
        Original o = original.get();
        int ejercicio = ejercicios.exigirAbierto(entidad, fecha);
        jdbc.sql("""
                INSERT INTO movimiento (id, entidad_id, ejercicio, fecha, tipo, cuenta_id, categoria_id, importe, concepto,
                       origen, donativo_id, rectifica_id, creado_por)
                VALUES (:id, :e, :j, :f, 'INGRESO', :c, :cat, :i, :con, 'RECTIFICACION', :d, :m, :u) ON CONFLICT DO NOTHING""")
                .param("id", UUID.randomUUID()).param("e", entidad).param("j", ejercicio).param("f", fecha)
                .param("c", o.cuenta()).param("cat", o.categoria()).param("i", o.importe().negate())
                .param("con", recortar(TextosTesoreria.texto("libro.concepto.rectificacion_donativo", donante,
                        motivo == null ? "" : motivo), 200))
                .param("d", donativoId).param("m", o.movimiento()).param("u", usuario()).update();
    }

    /** Movimiento del libro que generó un pago de factura, si lo hay. */
    java.util.Optional<UUID> movimientoDePago(UUID entidad, UUID pagoId) {
        return jdbc.sql("SELECT id FROM movimiento WHERE entidad_id = :e AND origen = 'FACTURA' AND pago_factura_id = :p")
                .param("e", entidad).param("p", pagoId).query(UUID.class).optional();
    }

    // --- Movimientos manuales ---------------------------------------------------------------------

    private record Fila(UUID id, int ejercicio, LocalDate fecha, TipoMovimiento tipo, UUID cuentaId, String cuenta,
            UUID destinoId, String destino, UUID categoriaId, String categoria, BigDecimal importe, String concepto,
            String nota, OrigenMovimiento origen, UUID reciboId, UUID remesaId, UUID facturaId, boolean cerrado,
            long version) {
    }

    private static final String SELECT = """
            SELECT m.id, m.ejercicio, m.fecha, m.tipo, m.cuenta_id, c.nombre AS cuenta, m.cuenta_destino_id,
                   d.nombre AS destino, m.categoria_id, cat.nombre AS categoria, m.importe, m.concepto, m.nota, m.origen,
                   co.recibo_id, COALESCE(m.remesa_id, co.remesa_id) AS remesa_id, pf.factura_id,
                   e.estado = 'CERRADO' AS cerrado, m.version
              FROM movimiento m
              JOIN ejercicio_contable e ON e.entidad_id = m.entidad_id AND e.ejercicio = m.ejercicio
              JOIN cuenta_tesoreria c ON c.entidad_id = m.entidad_id AND c.id = m.cuenta_id
              LEFT JOIN cuenta_tesoreria d ON d.entidad_id = m.entidad_id AND d.id = m.cuenta_destino_id
              LEFT JOIN categoria_movimiento cat ON cat.entidad_id = m.entidad_id AND cat.id = m.categoria_id
              LEFT JOIN cobro co ON co.entidad_id = m.entidad_id AND co.id = m.cobro_id
              LEFT JOIN pago_factura pf ON pf.entidad_id = m.entidad_id AND pf.id = m.pago_factura_id
            """;

    private static Fila fila(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Fila(rs.getObject("id", UUID.class), rs.getInt("ejercicio"), rs.getObject("fecha", LocalDate.class),
                TipoMovimiento.valueOf(rs.getString("tipo")), rs.getObject("cuenta_id", UUID.class), rs.getString("cuenta"),
                rs.getObject("cuenta_destino_id", UUID.class), rs.getString("destino"),
                rs.getObject("categoria_id", UUID.class), rs.getString("categoria"), rs.getBigDecimal("importe"),
                rs.getString("concepto"), rs.getString("nota"), OrigenMovimiento.valueOf(rs.getString("origen")),
                rs.getObject("recibo_id", UUID.class), rs.getObject("remesa_id", UUID.class),
                rs.getObject("factura_id", UUID.class), rs.getBoolean("cerrado"),
                rs.getLong("version"));
    }

    private static MovimientoVista vista(Fila f) {
        return new MovimientoVista(f.id(), f.ejercicio(), f.fecha(), f.tipo(), f.cuentaId(), f.cuenta(), f.destinoId(),
                f.destino(), f.categoriaId(), f.categoria(), f.importe(), f.concepto(), f.nota(), f.origen(), f.reciboId(),
                f.remesaId(), f.facturaId(), f.origen() == OrigenMovimiento.MANUAL && !f.cerrado(), f.version());
    }

    /** Filtros del libro; todos opcionales. Sin ejercicio, el actual. */
    public record Filtro(Integer ejercicio, UUID cuenta, TipoMovimiento tipo, UUID categoria, String origen,
            LocalDate desde, LocalDate hasta, String texto) {
    }

    /** La parte {@code WHERE} de una consulta del libro con sus parámetros. */
    private record Consulta(String donde, Map<String, Object> parametros) {
    }

    private Consulta consulta(UUID entidad, Filtro filtro) {
        int ejercicio = filtro.ejercicio() == null ? ejercicios.actualSinCrear(entidad) : filtro.ejercicio();
        StringBuilder donde = new StringBuilder(" WHERE m.entidad_id = :e AND m.ejercicio = :j");
        Map<String, Object> p = new HashMap<>();
        p.put("e", entidad);
        p.put("j", ejercicio);
        if (filtro.cuenta() != null) {
            donde.append(" AND (m.cuenta_id = :cu OR m.cuenta_destino_id = :cu)");
            p.put("cu", filtro.cuenta());
        }
        if (filtro.tipo() != null) {
            donde.append(" AND m.tipo = :t");
            p.put("t", filtro.tipo().name());
        }
        if (filtro.categoria() != null) {
            donde.append(" AND m.categoria_id = :cat");
            p.put("cat", filtro.categoria());
        }
        if ("MANUAL".equals(filtro.origen())) {
            donde.append(" AND m.origen = 'MANUAL'");
        } else if ("AUTOMATICO".equals(filtro.origen())) {
            donde.append(" AND m.origen <> 'MANUAL'");
        } else if (filtro.origen() != null && !filtro.origen().isBlank()) {
            throw ExcepcionNegocio.campoInvalido("origen", "Origen no válido.");
        }
        if (filtro.desde() != null) {
            donde.append(" AND m.fecha >= :desde");
            p.put("desde", filtro.desde());
        }
        if (filtro.hasta() != null) {
            donde.append(" AND m.fecha <= :hasta");
            p.put("hasta", filtro.hasta());
        }
        if (filtro.texto() != null && !filtro.texto().isBlank()) {
            String t = filtro.texto().strip();
            if (t.length() > 100) {
                throw ExcepcionNegocio.campoInvalido("q", "Texto de búsqueda demasiado largo.");
            }
            donde.append(" AND (m.concepto ILIKE :q OR m.nota ILIKE :q)");
            p.put("q", "%" + t.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        return new Consulta(donde.toString(), p);
    }

    @Transactional
    public PaginaMovimientos listar(Filtro filtro, int pagina) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (pagina < 0) {
            throw ExcepcionNegocio.campoInvalido("pagina", "La página no puede ser negativa.");
        }
        Consulta consulta = consulta(entidad, filtro);
        String donde = consulta.donde();
        Map<String, Object> p = consulta.parametros();
        var cifras = jdbc.sql("""
                SELECT count(*), COALESCE(SUM(m.importe) FILTER (WHERE m.tipo = 'INGRESO'), 0),
                       COALESCE(SUM(m.importe) FILTER (WHERE m.tipo = 'GASTO'), 0) FROM movimiento m""" + donde);
        p.forEach(cifras::param);
        Object[] totales = cifras.query((rs, n) -> new Object[] { rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3) })
                .single();
        var datos = jdbc.sql(SELECT + donde + " ORDER BY m.fecha DESC, m.creado DESC, m.id LIMIT :l OFFSET :o");
        p.forEach(datos::param);
        datos.param("l", TAMANO_PAGINA).param("o", (long) pagina * TAMANO_PAGINA);
        List<MovimientoVista> elementos = new ArrayList<>(datos.query(LibroService::fila).list().stream()
                .map(LibroService::vista).toList());
        BigDecimal ingresos = (BigDecimal) totales[1];
        BigDecimal gastos = (BigDecimal) totales[2];
        return new PaginaMovimientos(elementos, pagina, TAMANO_PAGINA, (Long) totales[0], ingresos, gastos,
                ingresos.subtract(gastos));
    }

    /**
     * Movimientos del filtro para exportarlos (S35), del más antiguo al más reciente. {@code 422 demasiadas_filas} si
     * pasan de {@code limite}.
     */
    List<MovimientoVista> paraExportar(Filtro filtro, int limite) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Consulta consulta = consulta(entidad, filtro);
        var cuenta = jdbc.sql("SELECT count(*) FROM movimiento m" + consulta.donde());
        consulta.parametros().forEach(cuenta::param);
        if (cuenta.query(Long.class).single() > limite) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_FILAS,
                    "Hay más de " + limite + " movimientos. Acota el filtro (fechas, cuenta o categoría).");
        }
        var datos = jdbc.sql(SELECT + consulta.donde() + " ORDER BY m.fecha, m.creado, m.id");
        consulta.parametros().forEach(datos::param);
        return datos.query(LibroService::fila).list().stream().map(LibroService::vista).toList();
    }

    @Transactional(readOnly = true)
    public MovimientoVista detalle(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return vista(buscar(entidad, id, false));
    }

    private Fila buscar(UUID entidad, UUID id, boolean bloquear) {
        return jdbc.sql(SELECT + " WHERE m.entidad_id = :e AND m.id = :id" + (bloquear ? " FOR UPDATE OF m" : ""))
                .param("e", entidad).param("id", id).query(LibroService::fila).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    @Transactional
    public MovimientoVista crear(DatosMovimiento datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Validado v = validar(entidad, datos);
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO movimiento (id, entidad_id, ejercicio, fecha, tipo, cuenta_id, cuenta_destino_id, categoria_id,
                       importe, concepto, nota, origen, creado_por)
                VALUES (:id, :e, :j, :f, :t, :c, :d, :cat, :i, :con, :n, 'MANUAL', :u)""")
                .param("id", id).param("e", entidad).param("j", v.ejercicio()).param("f", datos.fecha())
                .param("t", datos.tipo().name()).param("c", datos.cuentaId()).param("d", v.destino())
                .param("cat", v.categoria()).param("i", datos.importe()).param("con", datos.concepto().strip())
                .param("n", limpia(datos.nota())).param("u", usuario()).update();
        auditor.registrar("movimiento.crear", "movimiento", id, resumen(datos));
        return vista(buscar(entidad, id, false));
    }

    @Transactional
    public MovimientoVista modificar(UUID id, DatosMovimiento datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Fila antes = editable(entidad, id, datos.version());
        Validado v = validar(entidad, datos);
        jdbc.sql("""
                UPDATE movimiento SET ejercicio = :j, fecha = :f, tipo = :t, cuenta_id = :c, cuenta_destino_id = :d,
                       categoria_id = :cat, importe = :i, concepto = :con, nota = :n, modificado = now(),
                       version = version + 1
                 WHERE entidad_id = :e AND id = :id""")
                .param("j", v.ejercicio()).param("f", datos.fecha()).param("t", datos.tipo().name())
                .param("c", datos.cuentaId()).param("d", v.destino()).param("cat", v.categoria())
                .param("i", datos.importe()).param("con", datos.concepto().strip()).param("n", limpia(datos.nota()))
                .param("e", entidad).param("id", id).update();
        Map<String, Object> detalle = new HashMap<>(resumen(datos));
        detalle.put("antes_fecha", antes.fecha().toString());
        detalle.put("antes_importe", antes.importe().toPlainString());
        auditor.registrar("movimiento.modificar", "movimiento", id, detalle);
        return vista(buscar(entidad, id, false));
    }

    @Transactional
    public void borrar(UUID id, Long version) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Fila f = editable(entidad, id, version);
        jdbc.sql("DELETE FROM movimiento WHERE entidad_id = :e AND id = :id").param("e", entidad).param("id", id).update();
        auditor.registrar("movimiento.borrar", "movimiento", id, Map.of("tipo", f.tipo().name(), "fecha",
                f.fecha().toString(), "importe", f.importe().toPlainString(), "concepto", recortar(f.concepto(), 60)));
    }

    /** Un movimiento manual de un ejercicio abierto, con la versión que vio quien lo cambia. */
    private Fila editable(UUID entidad, UUID id, Long version) {
        Fila f = buscar(entidad, id, true);
        if (f.origen() != OrigenMovimiento.MANUAL) {
            throw new ExcepcionNegocio(CodigoError.MOVIMIENTO_AUTOMATICO);
        }
        ejercicios.exigirAbierto(entidad, f.fecha());
        if (version == null || version != f.version()) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO,
                    "Otra persona ha cambiado este movimiento. Recarga la página y vuelve a intentarlo.");
        }
        return f;
    }

    private record Validado(int ejercicio, UUID destino, UUID categoria) {
    }

    private Validado validar(UUID entidad, DatosMovimiento d) {
        if (d.fecha().isAfter(EjerciciosContablesService.hoy())) {
            throw ExcepcionNegocio.campoInvalido("fecha", "La fecha no puede ser futura.");
        }
        if (d.importe().scale() > 2 || d.importe().signum() <= 0) {
            throw ExcepcionNegocio.campoInvalido("importe", "El importe debe ser mayor que cero y con dos decimales como máximo.");
        }
        var cuenta = cuentas.buscar(entidad, d.cuentaId()).filter(c -> !c.archivada())
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.CUENTA_NO_VALIDA));
        UUID destino = null;
        UUID categoria = null;
        int aperturaMinima = cuenta.ejercicioApertura();
        if (d.tipo() == TipoMovimiento.TRASPASO) {
            if (d.cuentaDestinoId() == null || d.cuentaDestinoId().equals(d.cuentaId())) {
                throw ExcepcionNegocio.campoInvalido("cuentaDestinoId", "Elige una cuenta de destino distinta de la de origen.");
            }
            var dest = cuentas.buscar(entidad, d.cuentaDestinoId()).filter(c -> !c.archivada())
                    .orElseThrow(() -> new ExcepcionNegocio(CodigoError.CUENTA_NO_VALIDA));
            destino = dest.id();
            aperturaMinima = Math.max(aperturaMinima, dest.ejercicioApertura());
        } else {
            if (d.categoriaId() == null) {
                throw ExcepcionNegocio.campoInvalido("categoriaId", "Elige una categoría.");
            }
            var cat = categorias.buscar(entidad, d.categoriaId())
                    .filter(c -> !c.archivada() && c.tipo() == d.tipo())
                    .orElseThrow(() -> new ExcepcionNegocio(CodigoError.CATEGORIA_NO_VALIDA));
            categoria = cat.id();
        }
        int ejercicio = ejercicios.exigirAbierto(entidad, d.fecha());
        if (ejercicio < aperturaMinima) {
            throw ExcepcionNegocio.campoInvalido("fecha",
                    "La cuenta empieza en el ejercicio " + ejercicios.etiqueta(entidad, aperturaMinima)
                            + ": la fecha no puede ser anterior.");
        }
        return new Validado(ejercicio, destino, categoria);
    }

    private static Map<String, Object> resumen(DatosMovimiento d) {
        // El concepto (texto libre, puede llevar nombres) no se audita: queda en el propio movimiento.
        return Map.of("tipo", d.tipo().name(), "fecha", d.fecha().toString(), "importe", d.importe().toPlainString());
    }

    private static String limpia(String nota) {
        return nota == null || nota.isBlank() ? null : nota.strip();
    }

    private static String recortar(String texto, int max) {
        return texto.length() <= max ? texto : texto.substring(0, max);
    }

    private static UUID usuario() {
        return ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
    }
}

package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.sepa.MotivosDevolucion;
import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.api.HermanoReferencia;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.LimitadorPeticiones;
import es.mananta.entidad.EntidadService;
import es.mananta.tesoreria.api.AnalisisDevoluciones;
import es.mananta.tesoreria.api.DatosDevolucionManual;
import es.mananta.tesoreria.api.DetalleRemesa;
import es.mananta.tesoreria.api.DevolucionPrevista;
import es.mananta.tesoreria.api.EstadoRecibo;
import es.mananta.tesoreria.api.ImportacionDevoluciones;
import es.mananta.tesoreria.api.IncidenciaDevolucion;
import es.mananta.tesoreria.api.OrigenDevolucion;
import es.mananta.tesoreria.api.PaginaImportacionesDevolucion;
import es.mananta.tesoreria.api.ResultadoCobro;
import es.mananta.tesoreria.api.ResultadoDevoluciones;
import es.mananta.tesoreria.api.TipoIncidenciaDevolucion;

/**
 * Devoluciones de adeudos SEPA (S31). Un cargo de una remesa cargada se marca como devuelto una sola vez, importando
 * el pain.002 del banco o a mano: el cobro por domiciliación de cada recibo se anula con el motivo y el recibo queda
 * {@code DEVUELTO}. Aplicar toma el bloqueo por entidad y bloquea cargos y recibos: dos importaciones a la vez del
 * mismo fichero no pueden devolver dos veces. Cada fichero se recuerda por su huella y no se aplica dos veces.
 */
@Service
public class DevolucionesService {

    static final int ANALISIS_POR_MINUTO = 10;
    static final int TAMANO_PAGINA = 25;
    static final int MAX_VOLVER_A_REMESAR = 500;
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final JdbcClient jdbc;
    private final ContactosCensoService referencias;
    private final NumeradorRecibos numerador;
    private final RemesasService remesas;
    private final LimitadorPeticiones limitador;
    private final EntidadService entidades;
    private final Auditor auditor;
    private final LibroService libro;

    DevolucionesService(JdbcClient jdbc, ContactosCensoService referencias, NumeradorRecibos numerador,
            RemesasService remesas, LimitadorPeticiones limitador, EntidadService entidades, Auditor auditor,
            LibroService libro) {
        this.jdbc = jdbc;
        this.libro = libro;
        this.entidades = entidades;
        this.referencias = referencias;
        this.numerador = numerador;
        this.remesas = remesas;
        this.limitador = limitador;
        this.auditor = auditor;
    }

    // --- Importación ------------------------------------------------------------------------------

    /** Lee el fichero y lo cruza con las remesas de la entidad activa, sin cambiar nada. */
    @Transactional(readOnly = true)
    public AnalisisDevoluciones analizar(byte[] fichero) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (!limitador.permitir("devoluciones-analisis:" + usuario(), ANALISIS_POR_MINUTO)) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        LectorPain002.Informe informe = LectorPain002.leer(fichero);
        String huella = sha256(fichero);
        Analisis a = cruzar(entidad, informe);
        return new AnalisisDevoluciones(informe.formato(), huella, importadoEl(entidad, huella).orElse(null),
                a.previstas(), a.incidencias(), informe.otras(), a.total(), gastosPorDefecto(entidad));
    }

    /** Aplica las devoluciones del fichero, que debe ser el mismo y dar lo mismo que la vista previa. */
    @Transactional
    public ResultadoDevoluciones aplicar(byte[] fichero, String nombre, String huellaEsperada, BigDecimal totalEsperado,
            BigDecimal gastos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (!limitador.permitir("devoluciones-aplicar:" + usuario(), ANALISIS_POR_MINUTO)) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        LectorPain002.Informe informe = LectorPain002.leer(fichero);
        String huella = sha256(fichero);
        if (!huella.equalsIgnoreCase(huellaEsperada)) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_DISTINTO,
                    "El fichero no es el mismo que se revisó. Vuelve a subirlo.");
        }
        BigDecimal importeGastos = gastos(gastos);
        numerador.bloquear(entidad);
        if (importadoEl(entidad, huella).isPresent()) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_YA_IMPORTADO);
        }
        Analisis a = cruzar(entidad, informe);
        if (totalEsperado == null || a.total().compareTo(totalEsperado) != 0) {
            throw new ExcepcionNegocio(CodigoError.DEVOLUCIONES_CAMBIADAS);
        }
        if (a.previstas().isEmpty()) {
            // Sin nada que aplicar no se guarda la huella: el mismo fichero se puede volver a revisar más adelante.
            throw new ExcepcionNegocio(CodigoError.SIN_DEVOLUCIONES);
        }
        UUID usuario = usuario();
        UUID importacion = UUID.randomUUID();
        BigDecimal totalGastos = importeGastos.multiply(BigDecimal.valueOf(a.previstas().size()));
        jdbc.sql("""
                INSERT INTO devolucion_importacion (id, entidad_id, huella, formato, nombre_fichero, devoluciones,
                       incidencias, importe, gastos, creado_por)
                VALUES (:id, :e, :h, :f, :n, :d, :i, :t, :g, :u)""")
                .param("id", importacion).param("e", entidad).param("h", huella).param("f", informe.formato())
                .param("n", nombreFichero(nombre)).param("d", a.previstas().size()).param("i", a.incidencias().size())
                .param("t", a.total()).param("g", totalGastos).param("u", usuario).update();
        int recibos = 0;
        int conGastos = 0;
        for (DevolucionPrevista d : a.previstas()) {
            Aplicada r = devolver(entidad, d.adeudoId(), d.motivo(), d.fecha(), OrigenDevolucion.IMPORTACION,
                    importacion, importeGastos, usuario);
            recibos += r.recibos();
            conGastos += r.reciboGastos() == null ? 0 : 1;
        }
        auditor.registrar("devolucion.importar", "devolucion_importacion", importacion, Map.of("formato",
                informe.formato(), "devoluciones", a.previstas().size(), "incidencias", a.incidencias().size(),
                "importe", a.total().toPlainString(), "gastos", totalGastos.toPlainString(), "motivos",
                String.join(",", a.previstas().stream().map(DevolucionPrevista::motivo).distinct().sorted().toList())));
        return new ResultadoDevoluciones(importacion, a.previstas().size(), recibos, a.total(), conGastos, totalGastos);
    }

    @Transactional(readOnly = true)
    public PaginaImportacionesDevolucion historial(int pagina) {
        if (pagina < 0) {
            throw new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
        }
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        long total = jdbc.sql("SELECT count(*) FROM devolucion_importacion WHERE entidad_id = :e").param("e", entidad)
                .query(Long.class).single();
        List<ImportacionDevoluciones> elementos = jdbc.sql("""
                SELECT id, creado, formato, nombre_fichero, devoluciones, incidencias, importe, gastos
                  FROM devolucion_importacion WHERE entidad_id = :e ORDER BY creado DESC, id LIMIT :l OFFSET :o""")
                .param("e", entidad).param("l", TAMANO_PAGINA).param("o", (long) pagina * TAMANO_PAGINA)
                .query((rs, n) -> new ImportacionDevoluciones(rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(),
                        rs.getString(3), rs.getString(4), rs.getInt(5), rs.getInt(6), rs.getBigDecimal(7),
                        rs.getBigDecimal(8)))
                .list();
        return new PaginaImportacionesDevolucion(elementos, pagina, TAMANO_PAGINA, total);
    }

    // --- Marcado manual ---------------------------------------------------------------------------

    @Transactional
    public DetalleRemesa marcar(UUID remesaId, UUID adeudoId, DatosDevolucionManual datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        String motivo = datos.motivo().strip().toUpperCase(java.util.Locale.ROOT);
        if (!MotivosDevolucion.conocido(motivo)) {
            throw ExcepcionNegocio.campoInvalido("motivo", "Elige uno de los motivos de la lista.");
        }
        BigDecimal gastos = gastos(datos.gastos());
        numerador.bloquear(entidad);
        var remesa = jdbc.sql("SELECT estado, fecha_cobro FROM remesa WHERE entidad_id = :e AND id = :id FOR UPDATE")
                .param("e", entidad).param("id", remesaId)
                .query((rs, n) -> new Object[] { rs.getString(1), rs.getObject(2, LocalDate.class) }).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        boolean delaRemesa = jdbc.sql("SELECT count(*) FROM remesa_adeudo WHERE entidad_id = :e AND id = :a AND remesa_id = :r")
                .param("e", entidad).param("a", adeudoId).param("r", remesaId).query(Long.class).single() == 1;
        if (!delaRemesa) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        LocalDate fecha = fechaManual(remesa, datos.fecha());
        Aplicada r = devolver(entidad, adeudoId, motivo, fecha, OrigenDevolucion.MANUAL, null, gastos, usuario());
        auditor.registrar("devolucion.marcar", "remesa", remesaId, Map.of("recibos", r.recibos(), "importe",
                r.importe().toPlainString(), "motivo", motivo, "gastos", gastos.toPlainString()));
        return remesas.detalle(remesaId);
    }

    /**
     * El banco rechazó la remesa entera después de marcarla como cargada: todos los cargos que no estaban devueltos se
     * marcan como devueltos con el mismo motivo (y los gastos, si los hay, por cargo).
     */
    @Transactional
    public DetalleRemesa rechazar(UUID remesaId, DatosDevolucionManual datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        String motivo = datos.motivo().strip().toUpperCase(java.util.Locale.ROOT);
        if (!MotivosDevolucion.conocido(motivo)) {
            throw ExcepcionNegocio.campoInvalido("motivo", "Elige uno de los motivos de la lista.");
        }
        BigDecimal gastos = gastos(datos.gastos());
        numerador.bloquear(entidad);
        var remesa = jdbc.sql("SELECT estado, fecha_cobro FROM remesa WHERE entidad_id = :e AND id = :id FOR UPDATE")
                .param("e", entidad).param("id", remesaId)
                .query((rs, n) -> new Object[] { rs.getString(1), rs.getObject(2, LocalDate.class) }).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        if (!"CARGADA".equals(remesa[0])) {
            throw new ExcepcionNegocio(CodigoError.REMESA_NO_CARGADA);
        }
        LocalDate fecha = fechaManual(remesa, datos.fecha());
        List<UUID> adeudos = jdbc.sql("""
                SELECT id FROM remesa_adeudo WHERE entidad_id = :e AND remesa_id = :r AND devuelto IS NULL
                 ORDER BY orden""")
                .param("e", entidad).param("r", remesaId).query(UUID.class).list();
        if (adeudos.isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.REMESA_CON_DEVOLUCIONES);
        }
        UUID usuario = usuario();
        int recibos = 0;
        BigDecimal importe = BigDecimal.ZERO;
        for (UUID adeudo : adeudos) {
            Aplicada r = devolver(entidad, adeudo, motivo, fecha, OrigenDevolucion.MANUAL, null, gastos, usuario);
            recibos += r.recibos();
            importe = importe.add(r.importe());
        }
        auditor.registrar("remesa.rechazar", "remesa", remesaId, Map.of("adeudos", adeudos.size(), "recibos", recibos,
                "importe", importe.toPlainString(), "motivo", motivo, "gastos", gastos.toPlainString()));
        return remesas.detalle(remesaId);
    }

    /**
     * Fecha de una devolución marcada a mano: hoy por defecto, nunca futura y, si la remesa ya está cargada, no
     * anterior a su fecha de cobro. Solo se marcan devoluciones de remesas generadas (rechazo antes del cargo) o
     * cargadas.
     */
    private static LocalDate fechaManual(Object[] remesa, LocalDate pedida) {
        String estado = (String) remesa[0];
        if (!"CARGADA".equals(estado) && !"GENERADA".equals(estado)) {
            throw new ExcepcionNegocio(CodigoError.REMESA_NO_CARGADA);
        }
        LocalDate hoy = hoy();
        LocalDate fecha = pedida == null ? hoy : pedida;
        if (fecha.isAfter(hoy) || ("CARGADA".equals(estado) && fecha.isBefore((LocalDate) remesa[1]))) {
            throw ExcepcionNegocio.campoInvalido("fecha",
                    "La fecha de la devolución no puede ser futura ni anterior a la fecha de cobro de la remesa.");
        }
        return fecha;
    }

    // --- Nuevo intento ----------------------------------------------------------------------------

    /** Devueltos → pendientes: la próxima remesa los propone de nuevo. */
    @Transactional
    public ResultadoCobro volverARemesar(List<UUID> ids, boolean confirmado) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (ids.stream().anyMatch(java.util.Objects::isNull)) {
            throw ExcepcionNegocio.campoInvalido("recibos", "Falta algún recibo.");
        }
        Set<UUID> unicos = new java.util.TreeSet<>(ids);
        if (unicos.size() > MAX_VOLVER_A_REMESAR) {
            throw ExcepcionNegocio.campoInvalido("recibos", "Se pueden volver a remesar como máximo 500 recibos a la vez.");
        }
        record Fila(UUID id, EstadoRecibo estado, BigDecimal importe) {
        }
        List<Fila> filas = jdbc.sql("""
                SELECT id, estado, importe FROM recibo WHERE entidad_id = :e AND id IN (:ids) ORDER BY id FOR UPDATE""")
                .param("e", entidad).param("ids", unicos)
                .query((rs, n) -> new Fila(rs.getObject(1, UUID.class), EstadoRecibo.valueOf(rs.getString(2)),
                        rs.getBigDecimal(3)))
                .list();
        if (filas.size() != unicos.size()) {
            throw new ExcepcionNegocio(CodigoError.RECIBO_NO_ENCONTRADO);
        }
        if (filas.stream().anyMatch(f -> f.estado() != EstadoRecibo.DEVUELTO)) {
            throw new ExcepcionNegocio(CodigoError.RECIBO_NO_DEVUELTO);
        }
        if (!confirmado && motivos(entidad, unicos).values().stream().anyMatch(MotivosDevolucion::cuentaOMandatoInvalido)) {
            throw new ExcepcionNegocio(CodigoError.CONFIRMACION_REQUERIDA);
        }
        jdbc.sql("""
                UPDATE recibo SET estado = 'PENDIENTE', devuelto_desde = NULL, version = version + 1
                 WHERE entidad_id = :e AND id IN (:ids) AND estado = 'DEVUELTO'""")
                .param("e", entidad).param("ids", unicos).update();
        BigDecimal total = filas.stream().map(Fila::importe).reduce(BigDecimal.ZERO, BigDecimal::add);
        auditor.registrar("recibo.volver_a_remesar", "recibo", unicos.iterator().next(),
                Map.of("recibos", filas.size(), "importe", total.toPlainString(), "confirmado", confirmado, "ids",
                        String.join(",", unicos.stream().map(UUID::toString).toList())));
        return new ResultadoCobro(filas.size(), total);
    }

    /** Último motivo de devolución de cada recibo dado (de la entidad activa). */
    Map<UUID, String> motivos(UUID entidad, java.util.Collection<UUID> recibos) {
        Map<UUID, String> porRecibo = new HashMap<>();
        if (recibos.isEmpty()) {
            return porRecibo;
        }
        jdbc.sql("""
                SELECT DISTINCT ON (rr.recibo_id) rr.recibo_id, a.motivo_devolucion
                  FROM remesa_recibo rr JOIN remesa_adeudo a ON a.entidad_id = rr.entidad_id AND a.id = rr.adeudo_id
                 WHERE rr.entidad_id = :e AND rr.recibo_id IN (:ids) AND a.devuelto IS NOT NULL
                 ORDER BY rr.recibo_id, a.devuelto DESC""")
                .param("e", entidad).param("ids", recibos)
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), rs.getString(2)))
                .list().forEach(e -> porRecibo.put(e.getKey(), e.getValue()));
        return porRecibo;
    }

    // --- Núcleo -----------------------------------------------------------------------------------

    private record Aplicada(int recibos, BigDecimal importe, UUID reciboGastos) {
    }

    /**
     * Devuelve un cargo: bloquea el cargo y sus recibos, anula los cobros por domiciliación de esa remesa y deja los
     * recibos devueltos (o en el estado que den otros cobros vigentes), crea el recibo de gastos y suma a la remesa.
     */
    private Aplicada devolver(UUID entidad, UUID adeudoId, String motivo, LocalDate fecha, OrigenDevolucion origen,
            UUID importacion, BigDecimal gastos, UUID usuario) {
        record Cargo(UUID remesa, String referencia, UUID pagador, String endToEnd, BigDecimal importe,
                boolean devuelto, String estadoRemesa) {
        }
        Cargo c = jdbc.sql("""
                SELECT a.remesa_id, r.referencia, a.pagador_id, a.end_to_end_id, a.importe, a.devuelto IS NOT NULL,
                       r.estado
                  FROM remesa_adeudo a JOIN remesa r ON r.entidad_id = a.entidad_id AND r.id = a.remesa_id
                 WHERE a.entidad_id = :e AND a.id = :id FOR UPDATE OF a""")
                .param("e", entidad).param("id", adeudoId)
                .query((rs, n) -> new Cargo(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class),
                        rs.getString(4), rs.getBigDecimal(5), rs.getBoolean(6), rs.getString(7)))
                .optional().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        if (c.devuelto()) {
            throw new ExcepcionNegocio(CodigoError.ADEUDO_YA_DEVUELTO);
        }
        List<UUID> recibos = jdbc.sql("""
                SELECT r.id FROM remesa_recibo rr JOIN recibo r ON r.entidad_id = rr.entidad_id AND r.id = rr.recibo_id
                 WHERE rr.entidad_id = :e AND rr.adeudo_id = :a ORDER BY r.id FOR UPDATE OF r""")
                .param("e", entidad).param("a", adeudoId).query(UUID.class).list();
        String motivoCobro = TextosTesoreria.texto("devolucion.motivo.cobro", motivo, c.referencia());
        int devueltos = 0;
        if ("GENERADA".equals(c.estadoRemesa())) {
            // Rechazo antes del cargo: no hay cobro que anular; los recibos salen de la remesa como devueltos y, al
            // marcarla como cargada, solo se cobran los demás.
            if (!recibos.isEmpty()) {
                devueltos = jdbc.sql("""
                        UPDATE recibo SET estado = 'DEVUELTO', remesa_id = NULL, devuelto_desde = now(),
                               version = version + 1
                         WHERE entidad_id = :e AND id IN (:ids) AND remesa_id = :rm AND estado = 'REMESADO'""")
                        .param("e", entidad).param("ids", recibos).param("rm", c.remesa()).update();
            }
            recibos = List.of();
        }
        List<UUID> cobrosAnulados = new ArrayList<>();
        for (UUID recibo : recibos) {
            List<Map.Entry<UUID, BigDecimal>> anulados = jdbc.sql("""
                    UPDATE cobro SET anulado = now(), anulado_por = :u, motivo_anulacion = :m
                     WHERE entidad_id = :e AND recibo_id = :r AND remesa_id = :rm AND medio = 'DOMICILIACION'
                       AND anulado IS NULL RETURNING id, importe""")
                    .param("u", usuario).param("m", motivoCobro).param("e", entidad).param("r", recibo)
                    .param("rm", c.remesa())
                    .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), rs.getBigDecimal(2))).list();
            anulados.forEach(a -> cobrosAnulados.add(a.getKey()));
            BigDecimal anulado = anulados.stream().map(Map.Entry::getValue).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (anulado.signum() == 0) {
                continue; // Ya se resolvió a mano (cobro anulado antes): no se toca.
            }
            jdbc.sql("""
                    UPDATE recibo SET importe_cobrado = importe_cobrado - :a, remesa_id = NULL, version = version + 1,
                           devuelto_desde = now(),
                           estado = CASE WHEN importe_cobrado - :a = 0 THEN 'DEVUELTO'
                                         WHEN importe_cobrado - :a < importe THEN 'PARCIAL' ELSE 'COBRADO' END
                     WHERE entidad_id = :e AND id = :id""")
                    .param("a", anulado).param("e", entidad).param("id", recibo).update();
            devueltos++;
        }
        // El libro (S33) deja una rectificación negativa por cobro devuelto, con la fecha de la devolución.
        libro.rectificarCobros(entidad, cobrosAnulados, fecha, motivoCobro);
        // Si ningún recibo cambió (su cobro ya se había resuelto antes), el cargo queda marcado pero no se cobran
        // gastos ni cuenta como devolución de la remesa.
        UUID reciboGastos = devueltos > 0 && gastos.signum() > 0 ? crearGastos(entidad, c.pagador(), c.referencia(),
                c.endToEnd(), fecha, gastos, usuario) : null;
        jdbc.sql("""
                UPDATE remesa_adeudo SET devuelto = now(), devuelto_por = :u, fecha_devolucion = :f,
                       motivo_devolucion = :m, origen_devolucion = :o, devolucion_importacion_id = :i,
                       recibo_gastos_id = :g
                 WHERE entidad_id = :e AND id = :id""")
                .param("u", usuario).param("f", fecha).param("m", motivo).param("o", origen.name())
                .param("i", importacion).param("g", reciboGastos).param("e", entidad).param("id", adeudoId).update();
        if (devueltos == 0) {
            return new Aplicada(0, BigDecimal.ZERO.setScale(2), null);
        }
        jdbc.sql("""
                UPDATE remesa SET devueltos = devueltos + 1, importe_devuelto = importe_devuelto + :i,
                       version = version + 1 WHERE entidad_id = :e AND id = :id""")
                .param("i", c.importe()).param("e", entidad).param("id", c.remesa()).update();
        return new Aplicada(devueltos, c.importe(), reciboGastos);
    }

    private UUID crearGastos(UUID entidad, UUID pagador, String remesa, String endToEnd, LocalDate fecha,
            BigDecimal importe, UUID usuario) {
        UUID id = UUID.randomUUID();
        var inicio = entidades.inicioEjercicio();
        int ejercicio = CalendarioCuotas.ejercicioDe(fecha, inicio);
        int mes = (int) Math.min(12, java.time.temporal.ChronoUnit.MONTHS.between(
                CalendarioCuotas.inicio(ejercicio, inicio).withDayOfMonth(1), fecha.withDayOfMonth(1)) + 1);
        int numero = numerador.reservar(entidad, ejercicio, 1);
        jdbc.sql("""
                INSERT INTO recibo (id, entidad_id, ejercicio, numero, tipo, hermano_id, pagador_id, plazo, plazos,
                                    mes_inicio, fecha_inicio, fecha_fin, concepto, importe, forma_pago, creado_por)
                VALUES (:id, :e, :j, :n, 'GASTOS_DEVOLUCION', :p, :p, 1, 1, :m, :f, :f, :c, :i, 'DOMICILIACION', :u)""")
                .param("id", id).param("e", entidad).param("j", ejercicio).param("n", numero).param("p", pagador)
                .param("m", mes).param("f", fecha)
                .param("c", TextosTesoreria.texto("devolucion.gastos.concepto", endToEnd, remesa))
                .param("i", importe).param("u", usuario).update();
        return id;
    }

    // --- Cruce del fichero con las remesas --------------------------------------------------------

    private record Analisis(List<DevolucionPrevista> previstas, List<IncidenciaDevolucion> incidencias,
            BigDecimal total) {
    }

    private record CargoRemesa(UUID remesa, String referencia, String estado, UUID adeudo, UUID pagador,
            String titular, BigDecimal importe, boolean devuelto, int recibos) {
    }

    private Analisis cruzar(UUID entidad, LectorPain002.Informe informe) {
        List<DevolucionPrevista> previstas = new ArrayList<>();
        List<IncidenciaDevolucion> incidencias = new ArrayList<>();
        Optional<Object[]> remesa = informe.msgIdOriginal().isEmpty() ? Optional.empty() : jdbc.sql("""
                SELECT id, referencia, estado, fecha_cobro FROM remesa WHERE entidad_id = :e AND msg_id = :m""")
                .param("e", entidad).param("m", informe.msgIdOriginal())
                .query((rs, n) -> new Object[] { rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getObject(4, LocalDate.class) })
                .optional();
        List<LectorPain002.Transaccion> rechazadas = informe.rechazadas();
        if (informe.grupoRechazado()) {
            if (remesa.isPresent() && !"ANULADA".equals(remesa.get()[2])) {
                // El banco rechazó el fichero entero: cada cargo aún no devuelto se trata como rechazado con el motivo
                // del grupo.
                rechazadas = jdbc.sql("""
                        SELECT end_to_end_id FROM remesa_adeudo
                         WHERE entidad_id = :e AND remesa_id = :r AND devuelto IS NULL ORDER BY orden""")
                        .param("e", entidad).param("r", remesa.get()[0]).query(String.class).list().stream()
                        .map(e2e -> new LectorPain002.Transaccion(informe.msgIdOriginal(), e2e, informe.motivoGrupo(),
                                null))
                        .toList();
            } else {
                incidencias.add(new IncidenciaDevolucion(TipoIncidenciaDevolucion.REMESA_RECHAZADA,
                        remesa.map(r -> (String) r[1]).orElse(informe.msgIdOriginal()), informe.motivoGrupo(), null));
            }
        }
        Map<String, CargoRemesa> cargos = new HashMap<>();
        if (remesa.isPresent() && !rechazadas.isEmpty()) {
            Object[] r = remesa.get();
            jdbc.sql("""
                    SELECT a.end_to_end_id, a.id, a.pagador_id, a.titular, a.importe, a.devuelto IS NOT NULL,
                           (SELECT count(*) FROM remesa_recibo rr WHERE rr.entidad_id = a.entidad_id AND rr.adeudo_id = a.id)
                      FROM remesa_adeudo a WHERE a.entidad_id = :e AND a.remesa_id = :r AND a.end_to_end_id IN (:ids)""")
                    .param("e", entidad).param("r", r[0])
                    .param("ids", rechazadas.stream().map(LectorPain002.Transaccion::endToEndId).toList())
                    .query((rs, n) -> Map.entry(rs.getString(1), new CargoRemesa((UUID) r[0], (String) r[1],
                            (String) r[2], rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4),
                            rs.getBigDecimal(5), rs.getBoolean(6), rs.getInt(7))))
                    .list().forEach(e -> cargos.put(e.getKey(), e.getValue()));
        }
        Map<UUID, HermanoReferencia> nombres = new HashMap<>();
        Set<UUID> pagadores = new HashSet<>();
        cargos.values().forEach(c -> pagadores.add(c.pagador()));
        if (!pagadores.isEmpty()) {
            referencias.referencias(pagadores).forEach(h -> nombres.put(h.id(), h));
        }
        LocalDate fecha = informe.fecha() == null || informe.fecha().isAfter(hoy()) ? hoy() : informe.fecha();
        if (remesa.isPresent() && "CARGADA".equals(remesa.get()[2]) && fecha.isBefore((LocalDate) remesa.get()[3])) {
            fecha = (LocalDate) remesa.get()[3]; // Como en el marcado manual: nunca antes de la fecha de cobro.
        }
        Set<String> vistos = new HashSet<>();
        Map<UUID, DevolucionPrevista> porCargo = new LinkedHashMap<>();
        for (LectorPain002.Transaccion t : rechazadas) {
            CargoRemesa c = cargos.get(t.endToEndId());
            TipoIncidenciaDevolucion problema = null;
            if (!vistos.add(t.endToEndId())) {
                problema = TipoIncidenciaDevolucion.REPETIDA;
            } else if (c == null) {
                problema = TipoIncidenciaDevolucion.NO_ENCONTRADO;
            } else if ("ANULADA".equals(c.estado())) {
                problema = TipoIncidenciaDevolucion.REMESA_ANULADA;
            } else if (c.devuelto()) {
                problema = TipoIncidenciaDevolucion.YA_DEVUELTO;
            } else if (t.importe() != null && t.importe().compareTo(c.importe()) != 0) {
                problema = TipoIncidenciaDevolucion.IMPORTE_DISTINTO;
            }
            if (problema != null) {
                incidencias.add(new IncidenciaDevolucion(problema, t.endToEndId(), t.motivo(), t.importe()));
                continue;
            }
            HermanoReferencia h = nombres.get(c.pagador());
            porCargo.put(c.adeudo(), new DevolucionPrevista(c.remesa(), c.referencia(), c.adeudo(), t.endToEndId(),
                    c.pagador(), h == null ? null : h.numero(), c.titular(), c.recibos(), c.importe(), t.motivo(),
                    MotivosDevolucion.cuentaOMandatoInvalido(t.motivo()), fecha));
        }
        List<DevolucionPrevista> lista = new ArrayList<>(porCargo.values());
        BigDecimal total = lista.stream().map(DevolucionPrevista::importe).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2);
        return new Analisis(lista, incidencias, total);
    }

    // --- Auxiliares -------------------------------------------------------------------------------

    private Optional<Instant> importadoEl(UUID entidad, String huella) {
        return jdbc.sql("SELECT creado FROM devolucion_importacion WHERE entidad_id = :e AND huella = :h")
                .param("e", entidad).param("h", huella).query(java.sql.Timestamp.class).optional()
                .map(java.sql.Timestamp::toInstant);
    }

    BigDecimal gastosPorDefecto(UUID entidad) {
        return jdbc.sql("SELECT gastos_devolucion FROM cuota_configuracion WHERE entidad_id = :e")
                .param("e", entidad).query(BigDecimal.class).optional().orElse(BigDecimal.ZERO.setScale(2));
    }

    private static BigDecimal gastos(BigDecimal gastos) {
        if (gastos == null) {
            return BigDecimal.ZERO.setScale(2);
        }
        if (gastos.signum() < 0 || gastos.compareTo(new BigDecimal("100")) > 0 || gastos.scale() > 2) {
            throw ExcepcionNegocio.campoInvalido("gastos",
                    "Los gastos de devolución deben estar entre 0 y 100 € con dos decimales como máximo.");
        }
        return gastos.setScale(2);
    }

    private static String nombreFichero(String nombre) {
        if (nombre == null || nombre.isBlank()) {
            return null;
        }
        String limpio = nombre.replaceAll("[\\p{Cntrl}]", "").strip();
        return limpio.length() > 200 ? limpio.substring(0, 200) : limpio;
    }

    private static String sha256(byte[] contenido) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contenido));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static LocalDate hoy() {
        return LocalDate.now(MADRID);
    }

    private static UUID usuario() {
        return ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
    }
}

package es.mananta.suscripcion;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.MessageFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.cifrado.Cifrador;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.LimitadorPeticiones;
import es.mananta.comun.sepa.CalendarioTarget;
import es.mananta.comun.sepa.CaracteresSepa;
import es.mananta.comun.sepa.GeneradorPain008;
import es.mananta.comun.sepa.MotivosDevolucion;
import es.mananta.comun.sepa.SecuenciaAdeudo;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.EntidadListada;
import es.mananta.entidad.api.EstadoEntidad;
import es.mananta.entidad.api.FiltroEntidades;
import es.mananta.suscripcion.MandatosEntidadService.Acreedor;
import es.mananta.suscripcion.MandatosEntidadService.MandatoParaCobro;
import es.mananta.suscripcion.api.AdeudoCobro;
import es.mananta.suscripcion.api.CargoPrevisto;
import es.mananta.suscripcion.api.ConfiguracionCobros;
import es.mananta.suscripcion.api.CuotaMensual;
import es.mananta.suscripcion.api.CuotaPrevista;
import es.mananta.suscripcion.api.DatosRemesaCobro;
import es.mananta.suscripcion.api.DatosVistaPreviaCobro;
import es.mananta.suscripcion.api.DetalleRemesaCobro;
import es.mananta.suscripcion.api.EntidadExcluida;
import es.mananta.suscripcion.api.EstadoRemesaCobro;
import es.mananta.suscripcion.api.FicheroRemesaCobro;
import es.mananta.suscripcion.api.MotivoExclusionCobro;
import es.mananta.suscripcion.api.PaginaRemesasCobro;
import es.mananta.suscripcion.api.RemesaCobroResumen;
import es.mananta.suscripcion.api.VistaPreviaCobro;

/**
 * Cobro mensual de Mananta a las entidades por remesa SEPA (S39): una cuota por entidad y mes con el importe del plan
 * (IVA incluido) según sus hermanos activos al generar, sin prorrateo y desde el primer mes completo en que está
 * activa. Cada remesa es un fichero pain.008 con un cargo por entidad (la cuota del mes y las pendientes de antes).
 *
 * <p>Las cuotas se calculan contando hermanos dentro de cada entidad ({@link ContextoEntidad#ejecutarPara}) <b>antes</b>
 * de abrir la transacción de la generación; dentro, con un bloqueo global, se vuelve a planificar y se exige el mismo
 * total que en la vista previa.
 */
@Service
public class CobroEntidadesService {

    static final int DIAS_HABILES_MINIMOS = 2;
    static final int DIA_SUGERIDO = 5;
    static final int DIA_MES_SIGUIENTE = 20;
    static final int TAMANO_PAGINA = 20;
    static final int MAX_ENTIDADES = 1000;
    static final int DESCARGAS_POR_MINUTO = 20;
    private static final Logger LOG = LoggerFactory.getLogger(CobroEntidadesService.class);
    private static final ResourceBundle TEXTOS = ResourceBundle.getBundle("i18n.suscripcion", Locale.forLanguageTag("es"));
    private static final String RECURSO = "suscripcion_remesa";

    private final JdbcClient jdbc;
    private final SuscripcionService suscripciones;
    private final MandatosEntidadService mandatos;
    private final EntidadService entidades;
    private final Cifrador cifrador;
    private final Auditor auditor;
    private final LimitadorPeticiones limitador;
    private final TransactionTemplate transaccion;

    CobroEntidadesService(JdbcClient jdbc, SuscripcionService suscripciones, MandatosEntidadService mandatos,
            EntidadService entidades, Cifrador cifrador, Auditor auditor, LimitadorPeticiones limitador,
            PlatformTransactionManager transacciones) {
        this.limitador = limitador;
        this.jdbc = jdbc;
        this.suscripciones = suscripciones;
        this.mandatos = mandatos;
        this.entidades = entidades;
        this.cifrador = cifrador;
        this.auditor = auditor;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    // --- Configuración ---------------------------------------------------------------------------------------

    public ConfiguracionCobros configuracion() {
        LocalDate hoy = SuscripcionService.hoy();
        YearMonth mes = hoy.getDayOfMonth() >= DIA_MES_SIGUIENTE ? YearMonth.from(hoy).plusMonths(1) : YearMonth.from(hoy);
        LocalDate minima = fechaMinima(hoy);
        LocalDate sugerida = CalendarioTarget.habilDesde(mes.atDay(DIA_SUGERIDO));
        return new ConfiguracionCobros(mes, YearMonth.from(hoy).plusMonths(1), minima,
                sugerida.isBefore(minima) ? minima : sugerida, mandatos.acreedor().completo());
    }

    /** Primer mes que se cobra: el primero que empieza en {@code activaDesde} o después (sin prorrateo). */
    static YearMonth primerMes(LocalDate activaDesde) {
        YearMonth mes = YearMonth.from(activaDesde);
        return activaDesde.getDayOfMonth() == 1 ? mes : mes.plusMonths(1);
    }

    static LocalDate fechaMinima(LocalDate hoy) {
        return CalendarioTarget.sumarHabiles(hoy, DIAS_HABILES_MINIMOS);
    }

    // --- Vista previa y generación ---------------------------------------------------------------------------

    public VistaPreviaCobro vistaPrevia(DatosVistaPreviaCobro datos) {
        YearMonth mes = mesValido(datos.mes());
        LocalDate fecha = fechaCobroValida(datos.fechaCobro());
        acreedorObligatorio();
        Plan plan = planificar(mes, fecha, Set.of(), cuotasDeHoy());
        if (plan.cargos().isEmpty() && plan.excluidas().isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.SIN_CUOTAS_COBRABLES);
        }
        return new VistaPreviaCobro(mes, fecha, plan.cargos().stream().map(Cargo::vista).toList(), plan.excluidas(),
                plan.cuotas(), plan.total());
    }

    public DetalleRemesaCobro generar(DatosRemesaCobro datos) {
        YearMonth mes = mesValido(datos.mes());
        LocalDate fecha = fechaCobroValida(datos.fechaCobro());
        acreedorObligatorio();
        Set<UUID> excluidas = datos.entidadesExcluidas() == null ? Set.of() : new HashSet<>(datos.entidadesExcluidas());
        Map<UUID, CuotaMensual> cuotas = cuotasDeHoy();
        UUID id = transaccion.execute(estado -> generarEnTransaccion(mes, fecha, excluidas, cuotas, datos.totalEsperado()));
        return detalle(id);
    }

    private UUID generarEnTransaccion(YearMonth mes, LocalDate fecha, Set<UUID> excluidas,
            Map<UUID, CuotaMensual> cuotas, BigDecimal totalEsperado) {
        jdbc.sql("SELECT count(*) FROM (SELECT pg_advisory_xact_lock(hashtext('suscripcion-remesa'))) b")
                .query(Long.class).single();
        Acreedor acreedor = acreedorObligatorio();
        Plan plan = planificar(mes, fecha, excluidas, cuotas);
        if (plan.total().compareTo(totalEsperado) != 0) {
            throw new ExcepcionNegocio(CodigoError.CUOTAS_CAMBIADAS);
        }
        if (plan.cargos().isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.SIN_CUOTAS_COBRABLES);
        }
        UUID id = UUID.randomUUID();
        int anio = SuscripcionService.hoy().getYear();
        int numero = jdbc.sql("""
                INSERT INTO suscripcion_remesa_contador (anio, ultimo) VALUES (:a, 1)
                ON CONFLICT (anio) DO UPDATE SET ultimo = suscripcion_remesa_contador.ultimo + 1
                RETURNING ultimo""").param("a", anio).query(Integer.class).single();
        String referencia = String.format(Locale.ROOT, "MAN-%d-%04d", anio, numero);
        String msgId = referencia + "-" + id.toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        List<GeneradorPain008.Adeudo> xmlAdeudos = new ArrayList<>();
        for (int i = 0; i < plan.cargos().size(); i++) {
            Cargo c = plan.cargos().get(i);
            c.endToEndId = String.format(Locale.ROOT, "%s-%04d", referencia, i + 1);
            xmlAdeudos.add(new GeneradorPain008.Adeudo(c.endToEndId, c.importe(), c.mandato.referencia(),
                    c.mandato.fechaFirma(), c.titular(), c.iban, c.concepto, c.secuencia));
        }
        byte[] xml;
        try {
            xml = GeneradorPain008.generar(new GeneradorPain008.Cabecera(msgId,
                    LocalDateTime.now(SuscripcionService.MADRID).truncatedTo(ChronoUnit.SECONDS), acreedor.nombre(),
                    acreedor.iban(), acreedor.identificador(), fecha, referencia), xmlAdeudos);
        } catch (IllegalStateException | IllegalArgumentException e) {
            LOG.error("No se ha podido generar un fichero SEPA válido para la remesa {}", referencia, e);
            throw new ExcepcionNegocio(CodigoError.ERROR_INTERNO);
        }
        if (GeneradorPain008.suma(xmlAdeudos).compareTo(plan.total()) != 0) {
            throw new IllegalStateException("El total del fichero no cuadra con las cuotas");
        }
        UUID usuario = ContextoEntidad.usuario().orElse(null);
        jdbc.sql("""
                INSERT INTO suscripcion_remesa (id, anio, numero, referencia, mes, fecha_cobro, adeudos, cuotas, total,
                                                msg_id, xml_cifrado, xml_huella, creado_por)
                VALUES (:id, :a, :n, :r, :m, :f, :ad, :c, :t, :msg, :x, :h, :u)""")
                .param("id", id).param("a", anio).param("n", numero).param("r", referencia).param("m", mes.atDay(1))
                .param("f", fecha).param("ad", plan.cargos().size()).param("c", plan.cuotas()).param("t", plan.total())
                .param("msg", msgId).param("x", cifrador.cifrar(new String(xml, StandardCharsets.UTF_8)))
                .param("h", sha256(xml)).param("u", usuario).update();
        int orden = 0;
        for (Cargo c : plan.cargos()) {
            UUID adeudo = UUID.randomUUID();
            jdbc.sql("""
                    INSERT INTO suscripcion_adeudo (id, remesa_id, orden, entidad_id, mandato_id, mandato_referencia,
                           mandato_fecha_firma, secuencia, titular, iban_final, end_to_end_id, concepto, importe)
                    VALUES (:id, :r, :o, :e, :m, :mr, :mf, :s, :t, :if, :ee, :c, :i)""")
                    .param("id", adeudo).param("r", id).param("o", ++orden).param("e", c.entidadId)
                    .param("m", c.mandato.id()).param("mr", c.mandato.referencia())
                    .param("mf", c.mandato.fechaFirma()).param("s", c.secuencia.name())
                    .param("t", CaracteresSepa.texto(c.titular(), 70)).param("if", c.mandato.ibanFinal(c.iban))
                    .param("ee", c.endToEndId).param("c", CaracteresSepa.texto(c.concepto, 140))
                    .param("i", c.importe()).update();
            for (Cuota q : c.cuotas) {
                if (q.id() == null) {
                    try {
                        jdbc.sql("""
                                INSERT INTO suscripcion_cuota (id, entidad_id, mes, importe, plan_nombre, tramo, hermanos,
                                                               estado, remesa_id, adeudo_id)
                                VALUES (:id, :e, :m, :i, :p, :t, :h, 'REMESADA', :r, :a)""")
                                .param("id", UUID.randomUUID()).param("e", c.entidadId).param("m", q.mes().atDay(1))
                                .param("i", q.importe()).param("p", q.plan()).param("t", q.tramo())
                                .param("h", q.hermanos()).param("r", id).param("a", adeudo).update();
                    } catch (DuplicateKeyException e) {
                        throw new ExcepcionNegocio(CodigoError.CUOTAS_CAMBIADAS);
                    }
                } else {
                    int cambiadas = jdbc.sql("""
                            UPDATE suscripcion_cuota SET estado = 'REMESADA', remesa_id = :r, adeudo_id = :a,
                                   actualizado = now() WHERE id = :id AND estado = 'PENDIENTE'""")
                            .param("r", id).param("a", adeudo).param("id", q.id()).update();
                    if (cambiadas != 1) {
                        throw new ExcepcionNegocio(CodigoError.CUOTAS_CAMBIADAS);
                    }
                }
            }
        }
        for (Map.Entry<UUID, Cuota> p : plan.pendientesNuevas().entrySet()) {
            Cuota q = p.getValue();
            jdbc.sql("""
                    INSERT INTO suscripcion_cuota (id, entidad_id, mes, importe, plan_nombre, tramo, hermanos, estado)
                    VALUES (:id, :e, :m, :i, :p, :t, :h, 'PENDIENTE') ON CONFLICT (entidad_id, mes) DO NOTHING""")
                    .param("id", UUID.randomUUID()).param("e", p.getKey()).param("m", q.mes().atDay(1))
                    .param("i", q.importe()).param("p", q.plan()).param("t", q.tramo()).param("h", q.hermanos())
                    .update();
        }
        auditor.registrar("suscripcion_remesa.generar", RECURSO, id, Map.of("referencia", referencia, "mes",
                mes.toString(), "adeudos", plan.cargos().size(), "cuotas", plan.cuotas(), "importe",
                plan.total().toPlainString(), "pendientes", plan.pendientesNuevas().size()));
        return id;
    }

    // --- Planificación -----------------------------------------------------------------------------------------

    private record Cuota(UUID id, YearMonth mes, BigDecimal importe, String plan, int tramo, long hermanos) {
    }

    private static final class Cargo {
        final UUID entidadId;
        final String entidad;
        final MandatoParaCobro mandato;
        final String iban;
        final SecuenciaAdeudo secuencia;
        final List<Cuota> cuotas;
        final String concepto;
        String endToEndId;

        Cargo(UUID entidadId, String entidad, MandatoParaCobro mandato, String iban, SecuenciaAdeudo secuencia,
                List<Cuota> cuotas, String concepto) {
            this.entidadId = entidadId;
            this.entidad = entidad;
            this.mandato = mandato;
            this.iban = iban;
            this.secuencia = secuencia;
            this.cuotas = cuotas;
            this.concepto = concepto;
        }

        BigDecimal importe() {
            return cuotas.stream().map(Cuota::importe).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
        }

        String titular() {
            return mandato.titular();
        }

        CargoPrevisto vista() {
            return new CargoPrevisto(entidadId, entidad, secuencia, mandato.referencia(), mandato.ibanFinal(iban),
                    cuotas.stream().map(q -> new CuotaPrevista(q.mes(), q.importe(), q.plan(), q.hermanos(),
                            q.id() == null)).toList(), importe());
        }

        @Override
        public String toString() {
            return "Cargo[" + entidadId + "]";
        }
    }

    private record Plan(List<Cargo> cargos, List<EntidadExcluida> excluidas, int cuotas, BigDecimal total,
            Map<UUID, Cuota> pendientesNuevas) {
    }

    /**
     * Motivos de exclusión con los que la cuota del mes se crea igualmente como {@code PENDIENTE} (estabilización E9):
     * la entidad es cobrable y su mes no se pierde; entra en la siguiente remesa o se marca cobrada a mano.
     */
    private static final Set<MotivoExclusionCobro> QUEDA_PENDIENTE = Set.of(MotivoExclusionCobro.SIN_MANDATO,
            MotivoExclusionCobro.MANDATO_CADUCADO, MotivoExclusionCobro.CUOTAS_DEVUELTAS);

    /** Cuota de hoy de las entidades que se pueden cobrar (fuera de transacción: cuenta hermanos en cada una). */
    private Map<UUID, CuotaMensual> cuotasDeHoy() {
        Map<UUID, CuotaMensual> cuotas = new HashMap<>();
        for (EntidadListada e : todas()) {
            if (cobrable(e.estado())) {
                cuotas.put(e.id(), suscripciones.cuotaActual(e.id()));
            }
        }
        return cuotas;
    }

    private Plan planificar(YearMonth mes, LocalDate fecha, Set<UUID> excluidasAMano, Map<UUID, CuotaMensual> hoy) {
        Map<UUID, List<Cuota>> pendientes = new HashMap<>();
        jdbc.sql("""
                SELECT id, entidad_id, mes, importe, plan_nombre, tramo, hermanos FROM suscripcion_cuota
                 WHERE estado = 'PENDIENTE' AND mes <= :m ORDER BY mes""")
                .param("m", mes.atDay(1))
                .query((rs, n) -> {
                    pendientes.computeIfAbsent(rs.getObject(2, UUID.class), k -> new ArrayList<>())
                            .add(new Cuota(rs.getObject(1, UUID.class), YearMonth.from(rs.getObject(3, LocalDate.class)),
                                    rs.getBigDecimal(4), rs.getString(5), rs.getInt(6), rs.getInt(7)));
                    return null;
                }).list();
        Set<UUID> conCuotaDelMes = new HashSet<>(jdbc.sql("SELECT entidad_id FROM suscripcion_cuota WHERE mes = :m")
                .param("m", mes.atDay(1)).query(UUID.class).list());
        Set<UUID> conDevueltas = new HashSet<>(jdbc.sql(
                "SELECT DISTINCT entidad_id FROM suscripcion_cuota WHERE estado = 'DEVUELTA'").query(UUID.class).list());
        // Lecturas en bloque (antes, varias consultas por entidad con el cerrojo global tomado).
        Map<UUID, LocalDate> activasDesde = suscripciones.activasDesde();
        Map<UUID, MandatoParaCobro> vigentes = mandatos.vigentes();
        Set<UUID> mandatosUsados = new HashSet<>(jdbc.sql("""
                SELECT DISTINCT a.mandato_id FROM suscripcion_adeudo a
                  JOIN suscripcion_remesa r ON r.id = a.remesa_id
                  JOIN suscripcion_mandato m ON m.id = a.mandato_id
                 WHERE r.estado <> 'ANULADA' AND m.estado = 'VIGENTE'""").query(UUID.class).list());

        List<Cargo> cargos = new ArrayList<>();
        List<EntidadExcluida> excluidas = new ArrayList<>();
        Map<UUID, Cuota> pendientesNuevas = new HashMap<>();
        int numeroCuotas = 0;
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        for (EntidadListada e : todas()) {
            if (e.estado() == EstadoEntidad.PRUEBA) {
                if (!excluidasAMano.contains(e.id())) {
                    excluidas.add(new EntidadExcluida(e.id(), e.nombre(), MotivoExclusionCobro.EN_PRUEBA, null));
                }
                continue;
            }
            if (e.estado() == EstadoEntidad.SUSPENDIDA) {
                if (!excluidasAMano.contains(e.id())) {
                    excluidas.add(new EntidadExcluida(e.id(), e.nombre(), MotivoExclusionCobro.SUSPENDIDA, null));
                }
                continue;
            }
            LocalDate activaDesde = activasDesde.get(e.id());
            if (activaDesde == null) {
                if (!excluidasAMano.contains(e.id())) {
                    excluidas.add(new EntidadExcluida(e.id(), e.nombre(), MotivoExclusionCobro.EN_PRUEBA, null));
                }
                continue;
            }
            YearMonth primero = primerMes(activaDesde);
            List<Cuota> suyas = new ArrayList<>(pendientes.getOrDefault(e.id(), List.of()));
            Cuota nueva = null;
            MotivoExclusionCobro motivo = null;
            if (!conCuotaDelMes.contains(e.id())) {
                if (mes.isBefore(primero)) {
                    motivo = MotivoExclusionCobro.ANTES_DEL_PRIMER_MES;
                } else {
                    CuotaMensual c = hoy.get(e.id());
                    if (c == null || c.importe() == null) {
                        motivo = MotivoExclusionCobro.SIN_PLAN;
                    } else if (c.importe().signum() <= 0) {
                        motivo = MotivoExclusionCobro.CUOTA_CERO;
                    } else {
                        nueva = new Cuota(null, mes, c.importe().setScale(2), c.planNombre(), c.tramo(),
                                c.hermanosActivos());
                        suyas.add(nueva);
                    }
                }
            } else if (suyas.isEmpty()) {
                motivo = MotivoExclusionCobro.YA_INCLUIDA;
            }
            if (excluidasAMano.contains(e.id())) {
                // Desmarcada en la vista previa: su mes queda pendiente para otra remesa (no se pierde).
                if (nueva != null) {
                    pendientesNuevas.put(e.id(), nueva);
                }
                continue;
            }
            MandatoParaCobro mandato = vigentes.get(e.id());
            MotivoExclusionCobro bloqueo = null;
            if (conDevueltas.contains(e.id())) {
                bloqueo = MotivoExclusionCobro.CUOTAS_DEVUELTAS;
            } else if (!suyas.isEmpty() && mandato == null) {
                bloqueo = MotivoExclusionCobro.SIN_MANDATO;
            } else if (!suyas.isEmpty() && mandato.caducado(fecha)) {
                bloqueo = MotivoExclusionCobro.MANDATO_CADUCADO;
            }
            if (bloqueo != null) {
                if (nueva != null && QUEDA_PENDIENTE.contains(bloqueo)) {
                    pendientesNuevas.put(e.id(), nueva);
                }
                excluidas.add(new EntidadExcluida(e.id(), e.nombre(), bloqueo, null));
                continue;
            }
            if (suyas.isEmpty()) {
                excluidas.add(new EntidadExcluida(e.id(), e.nombre(), motivo,
                        motivo == MotivoExclusionCobro.ANTES_DEL_PRIMER_MES ? primero : null));
                continue;
            }
            SecuenciaAdeudo secuencia = mandato.fechaUltimoCobro() != null || mandatosUsados.contains(mandato.id())
                    ? SecuenciaAdeudo.RCUR : SecuenciaAdeudo.FRST;
            suyas.sort((a, b) -> a.mes().compareTo(b.mes()));
            Cargo cargo = new Cargo(e.id(), e.nombre(), mandato, mandatos.iban(mandato), secuencia, suyas,
                    concepto(e.nombre(), suyas));
            cargos.add(cargo);
            numeroCuotas += suyas.size();
            total = total.add(cargo.importe());
        }
        return new Plan(cargos, excluidas, numeroCuotas, total, pendientesNuevas);
    }

    /** «Cuota Mananta Corporación X 12/2026, 01/2027», adaptado al juego SEPA y a 140 caracteres. */
    static String concepto(String entidad, List<Cuota> cuotas) {
        StringBuilder meses = new StringBuilder();
        for (Cuota q : cuotas) {
            meses.append(meses.isEmpty() ? "" : ", ")
                    .append(String.format(Locale.ROOT, "%02d/%d", q.mes().getMonthValue(), q.mes().getYear()));
        }
        String completo = MessageFormat.format(TEXTOS.getString("cobro.concepto"), entidad, meses);
        return CaracteresSepa.texto(completo, 140);
    }

    /** Todas las entidades; con más de {@link #MAX_ENTIDADES} falla en vez de dejar fuera a las últimas sin avisar. */
    private List<EntidadListada> todas() {
        List<EntidadListada> todas = entidades.listar(new FiltroEntidades(null, null, null),
                PageRequest.of(0, MAX_ENTIDADES + 1, Sort.by("nombre").ascending().and(Sort.by("id")))).getContent();
        if (todas.size() > MAX_ENTIDADES) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_ENTIDADES);
        }
        return todas;
    }

    static boolean cobrable(EstadoEntidad estado) {
        return estado == EstadoEntidad.ACTIVA || estado == EstadoEntidad.SOLO_LECTURA;
    }

    // --- Cargar, anular y devoluciones ---------------------------------------------------------------------------

    /** Marca la remesa como cargada: sus cuotas quedan cobradas por domiciliación y los mandatos, usados. */
    @Transactional
    public DetalleRemesaCobro cargar(UUID id) {
        Cabecera r = bloquear(id, EstadoRemesaCobro.GENERADA, CodigoError.REMESA_NO_GENERADA);
        if (SuscripcionService.hoy().isBefore(r.fechaCobro())) {
            throw new ExcepcionNegocio(CodigoError.ANTES_DE_FECHA_COBRO);
        }
        int cuotas = jdbc.sql("""
                UPDATE suscripcion_cuota SET estado = 'COBRADA', medio_cobro = 'DOMICILIACION', fecha_cobro = :f,
                       actualizado = now() WHERE remesa_id = :r AND estado = 'REMESADA'""")
                .param("f", r.fechaCobro()).param("r", id).update();
        jdbc.sql("""
                UPDATE suscripcion_mandato m SET fecha_ultimo_cobro = GREATEST(COALESCE(m.fecha_ultimo_cobro, :f), :f)
                  FROM suscripcion_adeudo a WHERE a.remesa_id = :r AND a.mandato_id = m.id""")
                .param("f", r.fechaCobro()).param("r", id).update();
        jdbc.sql("""
                UPDATE suscripcion_remesa SET estado = 'CARGADA', cargada = now(), cargada_por = :u WHERE id = :id""")
                .param("u", ContextoEntidad.usuario().orElse(null)).param("id", id).update();
        auditor.registrar("suscripcion_remesa.cargar", RECURSO, id, Map.of("referencia", r.referencia(), "cuotas",
                cuotas, "importe", r.total().toPlainString()));
        return detalle(id);
    }

    /**
     * Anula una remesa generada: sus cuotas vuelven a pendientes y entrarán en la siguiente. Si ya se descargó o llegó
     * su fecha, hay que confirmar que el banco no la cobró.
     */
    @Transactional
    public DetalleRemesaCobro anular(UUID id, String motivo, boolean confirmado) {
        Cabecera r = bloquear(id, EstadoRemesaCobro.GENERADA, CodigoError.REMESA_NO_GENERADA);
        if (!confirmado && (r.descargada() != null || !SuscripcionService.hoy().isBefore(r.fechaCobro()))) {
            throw new ExcepcionNegocio(CodigoError.REMESA_DESCARGADA);
        }
        int cuotas = jdbc.sql("""
                UPDATE suscripcion_cuota SET estado = 'PENDIENTE', remesa_id = NULL, adeudo_id = NULL,
                       actualizado = now() WHERE remesa_id = :r AND estado = 'REMESADA'""")
                .param("r", id).update();
        jdbc.sql("""
                UPDATE suscripcion_remesa SET estado = 'ANULADA', anulada = now(), anulada_por = :u,
                       motivo_anulacion = :m WHERE id = :id""")
                .param("u", ContextoEntidad.usuario().orElse(null)).param("m", motivo.strip()).param("id", id).update();
        auditor.registrar("suscripcion_remesa.anular", RECURSO, id, Map.of("referencia", r.referencia(), "cuotas",
                cuotas, "descargada", r.descargada() != null, "confirmado", confirmado));
        return detalle(id);
    }

    /** Marca a mano un cargo de una remesa cargada como devuelto por el banco: sus cuotas quedan devueltas. */
    @Transactional
    public DetalleRemesaCobro devolver(UUID id, UUID adeudoId, String motivo, LocalDate fecha) {
        Cabecera r = bloquear(id, EstadoRemesaCobro.CARGADA, CodigoError.REMESA_NO_CARGADA);
        String codigo = motivo.strip().toUpperCase(Locale.ROOT);
        if (!MotivosDevolucion.conocido(codigo)) {
            throw ExcepcionNegocio.campoInvalido("motivo", "Elige un motivo de la lista.");
        }
        LocalDate dia = fecha == null ? SuscripcionService.hoy() : fecha;
        if (dia.isBefore(r.fechaCobro()) || dia.isAfter(SuscripcionService.hoy())) {
            throw ExcepcionNegocio.campoInvalido("fecha",
                    "La fecha de la devolución debe estar entre la fecha de cobro y hoy.");
        }
        record Adeudo(UUID entidad, BigDecimal importe, LocalDate devuelto) {
        }
        Adeudo a = jdbc.sql("""
                SELECT entidad_id, importe, devuelto_fecha FROM suscripcion_adeudo WHERE id = :a AND remesa_id = :r
                   FOR UPDATE""")
                .param("a", adeudoId).param("r", id)
                .query((rs, n) -> new Adeudo(rs.getObject(1, UUID.class), rs.getBigDecimal(2),
                        rs.getObject(3, LocalDate.class)))
                .optional().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        if (a.devuelto() != null) {
            throw new ExcepcionNegocio(CodigoError.ADEUDO_YA_DEVUELTO);
        }
        jdbc.sql("UPDATE suscripcion_adeudo SET devuelto_fecha = :f, devuelto_motivo = :m WHERE id = :a")
                .param("f", dia).param("m", codigo).param("a", adeudoId).update();
        int cuotas = jdbc.sql("""
                UPDATE suscripcion_cuota SET estado = 'DEVUELTA', medio_cobro = NULL, fecha_cobro = NULL,
                       motivo = :m, devuelta_el = :f, actualizado = now() WHERE adeudo_id = :a AND estado = 'COBRADA'""")
                .param("m", codigo).param("f", dia).param("a", adeudoId).update();
        jdbc.sql("""
                UPDATE suscripcion_remesa SET devueltos = devueltos + 1, importe_devuelto = importe_devuelto + :i
                 WHERE id = :id""").param("i", a.importe()).param("id", id).update();
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("referencia", r.referencia());
        detalle.put("adeudo", adeudoId.toString());
        detalle.put("motivo", codigo);
        detalle.put("cuotas", cuotas);
        detalle.put("importe", a.importe().toPlainString());
        ContextoEntidad.ejecutarPara(a.entidad(), () -> {
            auditor.registrar("suscripcion_remesa.devolucion", RECURSO, id, detalle);
            return null;
        });
        return detalle(id);
    }

    // --- Consultas y descarga ---------------------------------------------------------------------------------

    public PaginaRemesasCobro listar(int pagina) {
        if (pagina < 0) {
            throw new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
        }
        long total = jdbc.sql("SELECT count(*) FROM suscripcion_remesa").query(Long.class).single();
        List<RemesaCobroResumen> elementos = jdbc.sql(SELECT_RESUMEN
                + " ORDER BY creado DESC, numero DESC LIMIT :l OFFSET :o")
                .param("l", TAMANO_PAGINA).param("o", (long) pagina * TAMANO_PAGINA).query(CobroEntidadesService::resumen).list();
        return new PaginaRemesasCobro(elementos, total, pagina, TAMANO_PAGINA);
    }

    public DetalleRemesaCobro detalle(UUID id) {
        RemesaCobroResumen resumen = jdbc.sql(SELECT_RESUMEN + " WHERE id = :id").param("id", id)
                .query(CobroEntidadesService::resumen).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        Cabecera c = cabecera(id, false);
        Map<UUID, List<YearMonth>> meses = new HashMap<>();
        jdbc.sql("SELECT adeudo_id, mes FROM suscripcion_cuota WHERE adeudo_id IN "
                + "(SELECT id FROM suscripcion_adeudo WHERE remesa_id = :r) ORDER BY mes")
                .param("r", id).query((rs, n) -> {
                    meses.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>())
                            .add(YearMonth.from(rs.getObject(2, LocalDate.class)));
                    return null;
                }).list();
        List<AdeudoCobro> adeudos = jdbc.sql("""
                SELECT id, entidad_id, titular, secuencia, mandato_referencia, iban_final, concepto, importe,
                       devuelto_fecha, devuelto_motivo FROM suscripcion_adeudo WHERE remesa_id = :r ORDER BY orden""")
                .param("r", id)
                .query((rs, n) -> new AdeudoCobro(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getString(3), SecuenciaAdeudo.valueOf(rs.getString(4)), rs.getString(5), rs.getString(6),
                        rs.getString(7), rs.getBigDecimal(8), meses.getOrDefault(rs.getObject(1, UUID.class), List.of()),
                        rs.getObject(9, LocalDate.class), rs.getString(10)))
                .list();
        return new DetalleRemesaCobro(resumen, c.descargada(), c.cargada(), c.anulada(), c.motivoAnulacion(), adeudos);
    }

    /** El fichero de la remesa, tal cual se generó. */
    public FicheroRemesaCobro xml(UUID id) {
        Cabecera c = cabecera(id, false);
        String xml = jdbc.sql("SELECT xml_cifrado FROM suscripcion_remesa WHERE id = :id").param("id", id)
                .query(String.class).single();
        byte[] contenido = cifrador.descifrar(xml).getBytes(StandardCharsets.UTF_8);
        return new FicheroRemesaCobro(contenido, MessageFormat.format(TEXTOS.getString("cobro.xml.nombre"), c.referencia()),
                c.referencia());
    }

    @Transactional
    public FicheroRemesaCobro descargar(UUID id) {
        UUID usuario = ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
        if (!limitador.permitir("suscripcion-remesa-descarga:" + usuario, DESCARGAS_POR_MINUTO)) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        FicheroRemesaCobro d = xml(id);
        jdbc.sql("UPDATE suscripcion_remesa SET descargada = COALESCE(descargada, now()) WHERE id = :id")
                .param("id", id).update();
        auditor.registrar("suscripcion_remesa.descargar", RECURSO, id, Map.of("referencia", d.referencia()));
        return d;
    }

    // --- Auxiliares -------------------------------------------------------------------------------------------

    private static final String SELECT_RESUMEN = """
            SELECT id, referencia, mes, fecha_cobro, estado, adeudos, cuotas, total, devueltos, importe_devuelto, creado
              FROM suscripcion_remesa""";

    private static RemesaCobroResumen resumen(ResultSet rs, int n) throws SQLException {
        return new RemesaCobroResumen(rs.getObject("id", UUID.class), rs.getString("referencia"),
                YearMonth.from(rs.getObject("mes", LocalDate.class)), rs.getObject("fecha_cobro", LocalDate.class),
                EstadoRemesaCobro.valueOf(rs.getString("estado")), rs.getInt("adeudos"), rs.getInt("cuotas"),
                rs.getBigDecimal("total"), rs.getInt("devueltos"), rs.getBigDecimal("importe_devuelto"),
                rs.getTimestamp("creado").toInstant());
    }

    private record Cabecera(String referencia, LocalDate fechaCobro, EstadoRemesaCobro estado, BigDecimal total,
            Instant descargada, Instant cargada, Instant anulada, String motivoAnulacion) {
    }

    private Cabecera cabecera(UUID id, boolean bloquear) {
        return jdbc.sql("""
                SELECT referencia, fecha_cobro, estado, total, descargada, cargada, anulada, motivo_anulacion
                  FROM suscripcion_remesa WHERE id = :id""" + (bloquear ? " FOR UPDATE" : ""))
                .param("id", id)
                .query((rs, n) -> new Cabecera(rs.getString(1), rs.getObject(2, LocalDate.class),
                        EstadoRemesaCobro.valueOf(rs.getString(3)), rs.getBigDecimal(4), instante(rs.getTimestamp(5)),
                        instante(rs.getTimestamp(6)), instante(rs.getTimestamp(7)), rs.getString(8)))
                .optional().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private Cabecera bloquear(UUID id, EstadoRemesaCobro esperado, CodigoError siNo) {
        Cabecera c = cabecera(id, true);
        if (c.estado() != esperado) {
            throw new ExcepcionNegocio(siNo);
        }
        return c;
    }

    private Acreedor acreedorObligatorio() {
        return mandatos.acreedorParaRemesa()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.DATOS_ACREEDOR_INCOMPLETOS,
                        "Faltan los datos de Mananta como acreedor: titular, IBAN e identificador de acreedor SEPA."));
    }

    private static YearMonth mesValido(YearMonth mes) {
        YearMonth actual = YearMonth.from(SuscripcionService.hoy());
        if (mes.isAfter(actual.plusMonths(1)) || mes.isBefore(YearMonth.of(2020, 1))) {
            throw ExcepcionNegocio.campoInvalido("mes", "Solo se puede cobrar hasta el mes que viene.");
        }
        return mes;
    }

    private static LocalDate fechaCobroValida(LocalDate fecha) {
        LocalDate hoy = SuscripcionService.hoy();
        if (fecha.isBefore(fechaMinima(hoy)) || fecha.isAfter(hoy.plusYears(1)) || !CalendarioTarget.esHabil(fecha)) {
            throw new ExcepcionNegocio(CodigoError.FECHA_COBRO_INVALIDA);
        }
        return fecha;
    }

    private static Instant instante(java.sql.Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static String sha256(byte[] contenido) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contenido));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

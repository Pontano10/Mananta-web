package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.sepa.MotivosDevolucion;
import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.RemesasCensoService;
import es.mananta.censo.api.HermanoReferencia;
import es.mananta.censo.api.PagadorRemesa;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.cifrado.Cifrador;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.sepa.CalendarioTarget;
import es.mananta.comun.sepa.CaracteresSepa;
import es.mananta.comun.sepa.GeneradorPain008;
import es.mananta.comun.validacion.Identificadores;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.DatosEntidad;
import es.mananta.tesoreria.api.AdeudoRemesa;
import es.mananta.tesoreria.api.ConfiguracionRemesas;
import es.mananta.tesoreria.api.DatosRemesa;
import es.mananta.tesoreria.api.DatosVistaPreviaRemesa;
import es.mananta.tesoreria.api.DetalleRemesa;
import es.mananta.tesoreria.api.DevolucionAdeudo;
import es.mananta.tesoreria.api.OrigenDevolucion;
import es.mananta.tesoreria.api.EstadoRemesa;
import es.mananta.tesoreria.api.ExclusionRemesa;
import es.mananta.tesoreria.api.FormaEnvioRemesa;
import es.mananta.tesoreria.api.MotivoExclusion;
import es.mananta.tesoreria.api.PaginaRemesas;
import es.mananta.tesoreria.api.ReciboAdeudo;
import es.mananta.tesoreria.api.RemesaResumen;
import es.mananta.comun.sepa.SecuenciaAdeudo;
import es.mananta.tesoreria.api.VistaPreviaRemesa;

/**
 * Remesas SEPA de la entidad activa (S30). Agrupa los recibos domiciliados pendientes en un adeudo por pagador y
 * mandato, decide la secuencia FRST/RCUR por el historial del mandato y genera el fichero pain.008 (o, en envío
 * manual, la relación de cargos). Generar bloquea la entidad y los recibos: dos peticiones a la vez no pueden meter
 * el mismo recibo en dos remesas.
 */
@Service
public class RemesasService {

    static final int MAX_ADEUDOS = 5000;
    static final int TAMANO_PAGINA = 25;
    static final int DIAS_HABILES_MINIMOS = 2;
    static final int DIAS_SUGERIDOS = 5;
    private static final Logger LOG = LoggerFactory.getLogger(RemesasService.class);
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final int MAX_RECIBOS_CONCEPTO = 3;

    private final JdbcClient jdbc;
    private final RemesasCensoService censo;
    private final ContactosCensoService referencias;
    private final EntidadService entidades;
    private final NumeradorRecibos numerador;
    private final Cifrador cifrador;
    private final Auditor auditor;
    private final LibroService libro;

    RemesasService(JdbcClient jdbc, RemesasCensoService censo, ContactosCensoService referencias,
            EntidadService entidades, NumeradorRecibos numerador, Cifrador cifrador, Auditor auditor,
            LibroService libro) {
        this.libro = libro;
        this.jdbc = jdbc;
        this.censo = censo;
        this.referencias = referencias;
        this.entidades = entidades;
        this.numerador = numerador;
        this.cifrador = cifrador;
        this.auditor = auditor;
    }

    // --- Configuración ----------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public ConfiguracionRemesas configuracion() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        LocalDate hoy = hoy();
        BigDecimal gastos = jdbc.sql("SELECT gastos_devolucion FROM cuota_configuracion WHERE entidad_id = :e")
                .param("e", entidad).query(BigDecimal.class).optional().orElse(BigDecimal.ZERO.setScale(2));
        return new ConfiguracionRemesas(formaPorDefecto(entidad), fechaMinima(hoy),
                CalendarioTarget.habilDesde(hoy.plusDays(DIAS_SUGERIDOS)), acreedor(entidad) != null, gastos);
    }

    /** Cambia la forma de envío por defecto y, si vienen, los gastos de devolución por defecto (S31). */
    @Transactional
    public ConfiguracionRemesas configurar(FormaEnvioRemesa forma, BigDecimal gastos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        jdbc.sql("""
                INSERT INTO cuota_configuracion (entidad_id, forma_envio_remesa, gastos_devolucion, actualizado_por)
                VALUES (:e, :f, coalesce(CAST(:g AS NUMERIC), 0), :u)
                ON CONFLICT (entidad_id) DO UPDATE SET forma_envio_remesa = EXCLUDED.forma_envio_remesa,
                       gastos_devolucion = coalesce(CAST(:g AS NUMERIC), cuota_configuracion.gastos_devolucion),
                       actualizado = now(), actualizado_por = EXCLUDED.actualizado_por""")
                .param("e", entidad).param("f", forma.name()).param("g", gastos).param("u", usuario()).update();
        auditor.registrar("remesa.configurar", "cuota_configuracion", entidad, gastos == null
                ? Map.of("formaEnvio", forma.name())
                : Map.of("formaEnvio", forma.name(), "gastosDevolucion", gastos.toPlainString()));
        return configuracion();
    }

    private FormaEnvioRemesa formaPorDefecto(UUID entidad) {
        return jdbc.sql("SELECT forma_envio_remesa FROM cuota_configuracion WHERE entidad_id = :e")
                .param("e", entidad).query(String.class).optional().map(FormaEnvioRemesa::valueOf)
                .orElse(FormaEnvioRemesa.FICHERO_SEPA);
    }

    // --- Vista previa y generación ----------------------------------------------------------------

    @Transactional(readOnly = true)
    public VistaPreviaRemesa vistaPrevia(DatosVistaPreviaRemesa datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        LocalDate fecha = fechaCobroValida(datos.fechaCobro());
        LocalDate hasta = hasta(fecha, datos.hasta());
        Acreedor acreedor = acreedorObligatorio(entidad);
        Plan plan = planificar(entidad, fecha, hasta, false, Set.of(), acreedor.nombre());
        if (plan.adeudos().isEmpty() && plan.excluidos().isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.SIN_RECIBOS_REMESABLES);
        }
        return new VistaPreviaRemesa(fecha, hasta, plan.adeudos().stream().map(Adeudo::vista).toList(),
                plan.excluidos(), plan.recibos(), plan.total());
    }

    @Transactional
    public DetalleRemesa generar(DatosRemesa datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        LocalDate fecha = fechaCobroValida(datos.fechaCobro());
        LocalDate hasta = hasta(fecha, datos.hasta());
        Acreedor acreedor = acreedorObligatorio(entidad);
        numerador.bloquear(entidad);
        Set<UUID> excluidos = datos.pagadoresExcluidos() == null ? Set.of() : new HashSet<>(datos.pagadoresExcluidos());
        Plan plan = planificar(entidad, fecha, hasta, true, excluidos, acreedor.nombre());
        if (plan.adeudos().isEmpty()) {
            if (plan.total().compareTo(datos.totalEsperado()) != 0) {
                throw new ExcepcionNegocio(CodigoError.RECIBOS_CAMBIADOS);
            }
            throw new ExcepcionNegocio(CodigoError.SIN_RECIBOS_REMESABLES);
        }
        if (plan.adeudos().size() > MAX_ADEUDOS) {
            throw new ExcepcionNegocio(CodigoError.REMESA_DEMASIADO_GRANDE);
        }
        if (plan.total().compareTo(datos.totalEsperado()) != 0) {
            throw new ExcepcionNegocio(CodigoError.RECIBOS_CAMBIADOS);
        }

        UUID id = UUID.randomUUID();
        int anio = hoy().getYear();
        int numero = jdbc.sql("""
                INSERT INTO remesa_contador (entidad_id, anio, ultimo) VALUES (:e, :a, 1)
                ON CONFLICT (entidad_id, anio) DO UPDATE SET ultimo = remesa_contador.ultimo + 1
                RETURNING ultimo""").param("e", entidad).param("a", anio).query(Integer.class).single();
        String referencia = String.format(Locale.ROOT, "REM-%d-%04d", anio, numero);
        String msgId = referencia + "-" + id.toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        List<GeneradorPain008.Adeudo> xmlAdeudos = new ArrayList<>();
        for (int i = 0; i < plan.adeudos().size(); i++) {
            Adeudo a = plan.adeudos().get(i);
            a.endToEndId = String.format(Locale.ROOT, "%s-%05d", referencia, i + 1);
            xmlAdeudos.add(new GeneradorPain008.Adeudo(a.endToEndId, a.importe, a.pagador.mandato().referencia(),
                    a.pagador.mandato().fechaFirma(), a.pagador.titular(), a.pagador.iban(), a.concepto, a.secuencia));
        }
        String xmlCifrado = null;
        String huella = null;
        if (datos.formaEnvio() == FormaEnvioRemesa.FICHERO_SEPA) {
            byte[] xml;
            try {
                xml = GeneradorPain008.generar(new GeneradorPain008.Cabecera(msgId,
                        LocalDateTime.now(MADRID).truncatedTo(ChronoUnit.SECONDS), acreedor.nombre(), acreedor.iban(),
                        acreedor.id(), fecha, referencia), xmlAdeudos);
            } catch (IllegalStateException | IllegalArgumentException e) {
                LOG.error("No se ha podido generar un fichero SEPA válido para la remesa {}", referencia, e);
                throw new ExcepcionNegocio(CodigoError.ERROR_INTERNO);
            }
            if (GeneradorPain008.suma(xmlAdeudos).compareTo(plan.total()) != 0) {
                throw new IllegalStateException("El total del fichero no cuadra con los recibos");
            }
            xmlCifrado = cifrador.cifrar(new String(xml, StandardCharsets.UTF_8));
            huella = sha256(xml);
        }
        UUID usuario = usuario();
        jdbc.sql("""
                INSERT INTO remesa (id, entidad_id, anio, numero, referencia, forma_envio, fecha_cobro, hasta, adeudos,
                                    recibos, total, msg_id, acreedor_nombre, xml_cifrado, xml_huella, creado_por)
                VALUES (:id, :e, :a, :n, :r, :f, :fc, :h, :ad, :re, :t, :m, :an, :x, :xh, :u)""")
                .param("id", id).param("e", entidad).param("a", anio).param("n", numero).param("r", referencia)
                .param("f", datos.formaEnvio().name()).param("fc", fecha).param("h", hasta)
                .param("ad", plan.adeudos().size()).param("re", plan.recibos()).param("t", plan.total())
                .param("m", msgId).param("an", CaracteresSepa.texto(acreedor.nombre(), 70)).param("x", xmlCifrado)
                .param("xh", huella).param("u", usuario).update();
        int orden = 0;
        for (Adeudo a : plan.adeudos()) {
            UUID adeudo = UUID.randomUUID();
            String iban = normalizarIban(a.pagador.iban());
            jdbc.sql("""
                    INSERT INTO remesa_adeudo (id, entidad_id, remesa_id, orden, pagador_id, mandato_id,
                           mandato_referencia, mandato_fecha_firma, secuencia, titular, iban_cifrado, iban_final,
                           end_to_end_id, concepto, importe)
                    VALUES (:id, :e, :r, :o, :p, :m, :mr, :mf, :s, :t, :i, :if, :ee, :c, :imp)""")
                    .param("id", adeudo).param("e", entidad).param("r", id).param("o", ++orden)
                    .param("p", a.pagador.id()).param("m", a.pagador.mandato().id())
                    .param("mr", a.pagador.mandato().referencia()).param("mf", a.pagador.mandato().fechaFirma())
                    .param("s", a.secuencia.name()).param("t", CaracteresSepa.texto(a.pagador.titular(), 70))
                    .param("i", cifrador.cifrar(iban)).param("if", finalIban(iban))
                    .param("ee", a.endToEndId).param("c", CaracteresSepa.texto(a.concepto, 140))
                    .param("imp", a.importe).update();
            for (ReciboRemesable r : a.recibos) {
                jdbc.sql("""
                        INSERT INTO remesa_recibo (entidad_id, remesa_id, adeudo_id, recibo_id, importe)
                        VALUES (:e, :r, :a, :rc, :i)""")
                        .param("e", entidad).param("r", id).param("a", adeudo).param("rc", r.id())
                        .param("i", r.importe()).update();
            }
            int cambiados = jdbc.sql("""
                    UPDATE recibo SET estado = 'REMESADO', remesa_id = :r, version = version + 1
                     WHERE entidad_id = :e AND id IN (:ids) AND estado = 'PENDIENTE' AND importe_cobrado = 0""")
                    .param("r", id).param("e", entidad).param("ids", a.recibos.stream().map(ReciboRemesable::id).toList())
                    .update();
            if (cambiados != a.recibos.size()) {
                throw new ExcepcionNegocio(CodigoError.RECIBOS_CAMBIADOS);
            }
        }
        auditor.registrar("remesa.generar", "remesa", id, Map.of("referencia", referencia, "adeudos",
                plan.adeudos().size(), "recibos", plan.recibos(), "importe", plan.total().toPlainString(),
                "formaEnvio", datos.formaEnvio().name()));
        return detalle(id);
    }

    // --- Cargar y anular --------------------------------------------------------------------------

    /** Marca la remesa como cargada: cada recibo queda cobrado por domiciliación y cada mandato, usado. */
    @Transactional
    public DetalleRemesa cargar(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Cabecera r = bloquearGenerada(entidad, id);
        if (hoy().isBefore(r.fechaCobro())) {
            throw new ExcepcionNegocio(CodigoError.ANTES_DE_FECHA_COBRO);
        }
        UUID usuario = usuario();
        int recibos = jdbc.sql("""
                INSERT INTO cobro (id, entidad_id, recibo_id, fecha, importe, medio, remesa_id, creado_por)
                SELECT gen_random_uuid(), entidad_id, id, :f, importe, 'DOMICILIACION', :r, :u FROM recibo
                 WHERE entidad_id = :e AND remesa_id = :r AND estado = 'REMESADO'""")
                .param("f", r.fechaCobro()).param("r", id).param("u", usuario).param("e", entidad).update();
        jdbc.sql("""
                UPDATE recibo SET estado = 'COBRADO', importe_cobrado = importe, version = version + 1
                 WHERE entidad_id = :e AND remesa_id = :r AND estado = 'REMESADO'""")
                .param("e", entidad).param("r", id).update();
        List<UUID> mandatos = jdbc.sql("SELECT DISTINCT mandato_id FROM remesa_adeudo WHERE entidad_id = :e AND remesa_id = :r")
                .param("e", entidad).param("r", id).query(UUID.class).list();
        censo.anotarCobro(mandatos, r.fechaCobro());
        libro.apuntarRemesa(entidad, id, r.referencia(), r.fechaCobro());
        jdbc.sql("""
                UPDATE remesa SET estado = 'CARGADA', cargada = now(), cargada_por = :u, version = version + 1
                 WHERE entidad_id = :e AND id = :id""").param("u", usuario).param("e", entidad).param("id", id).update();
        auditor.registrar("remesa.cargar", "remesa", id, Map.of("referencia", r.referencia(), "recibos", recibos,
                "importe", r.total().toPlainString()));
        return detalle(id);
    }

    /**
     * Anula una remesa generada (el banco la rechazó o no se llegó a enviar): sus recibos vuelven a pendientes. Si ya
     * se descargó para el banco o ha llegado su fecha de cobro, hay que confirmar que el banco no la cobró: si la
     * cobró, la remesa siguiente cargaría otra vez los mismos recibos.
     */
    @Transactional
    public DetalleRemesa anular(UUID id, String motivo, boolean confirmado) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Cabecera r = bloquearGenerada(entidad, id);
        if (!confirmado && (r.descargada() != null || !hoy().isBefore(r.fechaCobro()))) {
            throw new ExcepcionNegocio(CodigoError.REMESA_DESCARGADA);
        }
        int recibos = jdbc.sql("""
                UPDATE recibo SET estado = 'PENDIENTE', remesa_id = NULL, version = version + 1
                 WHERE entidad_id = :e AND remesa_id = :r AND estado = 'REMESADO'""")
                .param("e", entidad).param("r", id).update();
        jdbc.sql("""
                UPDATE remesa SET estado = 'ANULADA', anulada = now(), anulada_por = :u, motivo_anulacion = :m,
                       version = version + 1 WHERE entidad_id = :e AND id = :id""")
                .param("u", usuario()).param("m", motivo.strip()).param("e", entidad).param("id", id).update();
        auditor.registrar("remesa.anular", "remesa", id, Map.of("referencia", r.referencia(), "recibos", recibos,
                "descargada", r.descargada() != null, "confirmado", confirmado));
        return detalle(id);
    }

    // --- Consultas --------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public PaginaRemesas listar(int pagina) {
        if (pagina < 0) {
            throw new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
        }
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        long total = jdbc.sql("SELECT count(*) FROM remesa WHERE entidad_id = :e").param("e", entidad)
                .query(Long.class).single();
        List<RemesaResumen> elementos = jdbc.sql("""
                SELECT id, referencia, forma_envio, fecha_cobro, estado, adeudos, recibos, total, creado, devueltos,
                       importe_devuelto FROM remesa
                 WHERE entidad_id = :e ORDER BY creado DESC, numero DESC LIMIT :l OFFSET :o""")
                .param("e", entidad).param("l", TAMANO_PAGINA).param("o", (long) pagina * TAMANO_PAGINA)
                .query((rs, n) -> new RemesaResumen(rs.getObject("id", UUID.class), rs.getString("referencia"),
                        FormaEnvioRemesa.valueOf(rs.getString("forma_envio")),
                        rs.getObject("fecha_cobro", LocalDate.class), EstadoRemesa.valueOf(rs.getString("estado")),
                        rs.getInt("adeudos"), rs.getInt("recibos"), rs.getBigDecimal("total"),
                        rs.getTimestamp("creado").toInstant(), rs.getInt("devueltos"),
                        rs.getBigDecimal("importe_devuelto")))
                .list();
        return new PaginaRemesas(elementos, pagina, TAMANO_PAGINA, total);
    }

    @Transactional(readOnly = true)
    public DetalleRemesa detalle(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Cabecera c = cabecera(entidad, id, false);
        record FilaAdeudo(UUID id, UUID pagador, String titular, String ibanFinal, String mandato, LocalDate firma,
                SecuenciaAdeudo secuencia, String concepto, BigDecimal importe, DevolucionAdeudo devolucion) {
        }
        List<FilaAdeudo> filas = jdbc.sql("""
                SELECT id, pagador_id, titular, iban_final, mandato_referencia, mandato_fecha_firma, secuencia,
                       concepto, importe, fecha_devolucion, motivo_devolucion, origen_devolucion, recibo_gastos_id
                  FROM remesa_adeudo WHERE entidad_id = :e AND remesa_id = :r ORDER BY orden""")
                .param("e", entidad).param("r", id)
                .query((rs, n) -> new FilaAdeudo(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getString(3), rs.getString(4), rs.getString(5), rs.getObject(6, LocalDate.class),
                        SecuenciaAdeudo.valueOf(rs.getString(7)), rs.getString(8), rs.getBigDecimal(9),
                        rs.getString(11) == null ? null : new DevolucionAdeudo(rs.getObject(10, LocalDate.class),
                                rs.getString(11), OrigenDevolucion.valueOf(rs.getString(12)),
                                MotivosDevolucion.cuentaOMandatoInvalido(rs.getString(11)),
                                rs.getObject(13, UUID.class))))
                .list();
        record FilaRecibo(UUID adeudo, UUID id, int ejercicio, int numero, UUID hermano, String concepto,
                BigDecimal importe) {
        }
        List<FilaRecibo> recibos = jdbc.sql("""
                SELECT rr.adeudo_id, r.id, r.ejercicio, r.numero, r.hermano_id, r.concepto, rr.importe
                  FROM remesa_recibo rr JOIN recibo r ON r.entidad_id = rr.entidad_id AND r.id = rr.recibo_id
                 WHERE rr.entidad_id = :e AND rr.remesa_id = :rm ORDER BY r.ejercicio, r.numero""")
                .param("e", entidad).param("rm", id)
                .query((rs, n) -> new FilaRecibo(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getInt(3), rs.getInt(4), rs.getObject(5, UUID.class), rs.getString(6), rs.getBigDecimal(7)))
                .list();
        Set<UUID> personas = new HashSet<>();
        filas.forEach(f -> personas.add(f.pagador()));
        recibos.forEach(r -> personas.add(r.hermano()));
        Map<UUID, HermanoReferencia> porId = referencias(personas);
        Map<UUID, List<ReciboAdeudo>> porAdeudo = new HashMap<>();
        for (FilaRecibo r : recibos) {
            porAdeudo.computeIfAbsent(r.adeudo(), k -> new ArrayList<>()).add(new ReciboAdeudo(r.id(),
                    numeroRecibo(r.ejercicio(), r.numero()), nombre(porId.get(r.hermano())), r.concepto(), r.importe()));
        }
        List<AdeudoRemesa> lista = filas.stream().map(f -> {
            HermanoReferencia p = porId.get(f.pagador());
            return new AdeudoRemesa(f.pagador(), p == null ? null : p.numero(), f.titular(), f.ibanFinal(), f.mandato(),
                    f.firma(), f.secuencia(), f.concepto(), f.importe(), porAdeudo.getOrDefault(f.id(), List.of()),
                    f.id(), f.devolucion());
        }).toList();
        boolean cargable = c.estado() == EstadoRemesa.GENERADA && !hoy().isBefore(c.fechaCobro());
        return new DetalleRemesa(id, c.referencia(), c.forma(), c.fechaCobro(), c.hasta(), c.estado(), c.adeudos(),
                c.recibos(), c.total(), c.creado(), c.cargada(), c.anulada(), c.motivoAnulacion(), cargable, lista,
                c.devueltos(), c.importeDevuelto());
    }

    /** El fichero pain.008 tal y como se generó (mismo contenido byte a byte). */
    @Transactional(readOnly = true)
    public Descarga xml(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Cabecera c = cabecera(entidad, id, false);
        if (c.forma() != FormaEnvioRemesa.FICHERO_SEPA) {
            throw new ExcepcionNegocio(CodigoError.REMESA_MANUAL);
        }
        exigirNoPurgada(entidad, id);
        String xml = jdbc.sql("SELECT xml_cifrado FROM remesa WHERE entidad_id = :e AND id = :id")
                .param("e", entidad).param("id", id).query(String.class).single();
        byte[] contenido = cifrador.descifrar(xml).getBytes(StandardCharsets.UTF_8);
        return new Descarga(contenido, TextosTesoreria.texto("remesa.xml.nombre", c.referencia()), c.referencia());
    }

    /** {@code 409 remesa_purgada} si el fichero y los IBAN ya se borraron por antigüedad (S44, {@link PurgaRemesas}). */
    private void exigirNoPurgada(UUID entidad, UUID id) {
        boolean purgada = jdbc.sql("SELECT datos_purgados_el IS NOT NULL FROM remesa WHERE entidad_id = :e AND id = :id")
                .param("e", entidad).param("id", id).query(Boolean.class).single();
        if (purgada) {
            throw new ExcepcionNegocio(CodigoError.REMESA_PURGADA);
        }
    }

    /** Anota la primera descarga del fichero o de la relación (para avisar antes de anular la remesa). */
    @Transactional
    public void anotarDescarga(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        jdbc.sql("UPDATE remesa SET descargada = now() WHERE entidad_id = :e AND id = :id AND descargada IS NULL")
                .param("e", entidad).param("id", id).update();
    }

    /** Fichero descargado y su nombre. */
    public record Descarga(byte[] contenido, String nombre, String referencia) {
    }

    /** Un cargo de la relación, con el IBAN completo descifrado (solo para la descarga). */
    record CargoRelacion(int orden, String titular, String iban, BigDecimal importe, String mandato, LocalDate firma,
            SecuenciaAdeudo secuencia, String concepto) {

        @Override
        public String toString() {
            return "CargoRelacion[" + orden + "]";
        }
    }

    /** Cabecera y cargos de la remesa para la relación de envío manual (también vale para las de fichero). */
    @Transactional(readOnly = true)
    public Relacion relacion(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Cabecera c = cabecera(entidad, id, false);
        exigirNoPurgada(entidad, id);
        String acreedor = jdbc.sql("SELECT acreedor_nombre FROM remesa WHERE entidad_id = :e AND id = :id")
                .param("e", entidad).param("id", id).query(String.class).single();
        List<CargoRelacion> cargos = jdbc.sql("""
                SELECT orden, titular, iban_cifrado, importe, mandato_referencia, mandato_fecha_firma, secuencia,
                       concepto FROM remesa_adeudo WHERE entidad_id = :e AND remesa_id = :r ORDER BY orden""")
                .param("e", entidad).param("r", id)
                .query((rs, n) -> new CargoRelacion(rs.getInt(1), rs.getString(2), cifrador.descifrar(rs.getString(3)),
                        rs.getBigDecimal(4), rs.getString(5), rs.getObject(6, LocalDate.class),
                        SecuenciaAdeudo.valueOf(rs.getString(7)), rs.getString(8)))
                .list();
        return new Relacion(c.referencia(), acreedor, c.fechaCobro(), c.total(), cargos);
    }

    record Relacion(String referencia, String acreedor, LocalDate fechaCobro, BigDecimal total,
            List<CargoRelacion> cargos) {
    }

    // --- Planificación ----------------------------------------------------------------------------

    private record ReciboRemesable(UUID id, int ejercicio, int numero, UUID hermano, UUID pagador, String concepto,
            BigDecimal importe) {
    }

    private static final class Adeudo {
        final PagadorRemesa pagador;
        final List<ReciboRemesable> recibos;
        final BigDecimal importe;
        final SecuenciaAdeudo secuencia;
        final String concepto;
        final Map<UUID, HermanoReferencia> nombres;
        String endToEndId;

        Adeudo(PagadorRemesa pagador, List<ReciboRemesable> recibos, SecuenciaAdeudo secuencia, String concepto,
                Map<UUID, HermanoReferencia> nombres) {
            this.pagador = pagador;
            this.recibos = recibos;
            this.importe = recibos.stream().map(ReciboRemesable::importe).reduce(BigDecimal.ZERO, BigDecimal::add);
            this.secuencia = secuencia;
            this.concepto = concepto;
            this.nombres = nombres;
        }

        AdeudoRemesa vista() {
            String iban = normalizarIban(pagador.iban());
            return new AdeudoRemesa(pagador.id(), pagador.numero(), pagador.titular(),
                    finalIban(iban), pagador.mandato().referencia(), pagador.mandato().fechaFirma(),
                    secuencia, CaracteresSepa.texto(concepto, 140), importe,
                    recibos.stream().map(r -> new ReciboAdeudo(r.id(), numeroRecibo(r.ejercicio(), r.numero()),
                            nombre(nombres.get(r.hermano())), r.concepto(), r.importe())).toList(), null, null);
        }
    }

    private record Plan(List<Adeudo> adeudos, List<ExclusionRemesa> excluidos, int recibos, BigDecimal total) {
    }

    private Plan planificar(UUID entidad, LocalDate fechaCobro, LocalDate hasta, boolean bloquear, Set<UUID> pagadoresExcluidos,
            String entidadNombre) {
        List<ReciboRemesable> recibos = jdbc.sql("""
                SELECT id, ejercicio, numero, hermano_id, pagador_id, concepto, importe FROM recibo
                 WHERE entidad_id = :e AND estado = 'PENDIENTE' AND importe_cobrado = 0
                   AND forma_pago = 'DOMICILIACION' AND fecha_inicio <= :h
                 ORDER BY pagador_id, ejercicio, numero""" + (bloquear ? " FOR UPDATE" : ""))
                .param("e", entidad).param("h", hasta)
                .query((rs, n) -> new ReciboRemesable(rs.getObject(1, UUID.class), rs.getInt(2), rs.getInt(3),
                        rs.getObject(4, UUID.class), rs.getObject(5, UUID.class), rs.getString(6), rs.getBigDecimal(7)))
                .list();
        Map<UUID, List<ReciboRemesable>> porPagador = new LinkedHashMap<>();
        recibos.forEach(r -> porPagador.computeIfAbsent(r.pagador(), k -> new ArrayList<>()).add(r));
        Map<UUID, PagadorRemesa> pagadores = censo.pagadores(porPagador.keySet(), fechaCobro);
        Set<UUID> personas = new HashSet<>(porPagador.keySet());
        recibos.forEach(r -> personas.add(r.hermano()));
        Map<UUID, HermanoReferencia> nombres = referencias(personas);
        Set<UUID> conDevueltos = pagadoresConDevueltos(entidad, porPagador.keySet());
        Set<UUID> usados = mandatosConAdeudos(entidad, pagadores.values().stream()
                .filter(p -> p.mandato() != null).map(p -> p.mandato().id()).toList());

        List<Adeudo> adeudos = new ArrayList<>();
        List<ExclusionRemesa> excluidos = new ArrayList<>();
        for (Map.Entry<UUID, List<ReciboRemesable>> e : porPagador.entrySet()) {
            PagadorRemesa p = pagadores.get(e.getKey());
            MotivoExclusion motivo = motivo(p);
            if (motivo == null && conDevueltos.contains(e.getKey())) {
                motivo = MotivoExclusion.RECIBOS_DEVUELTOS;
            }
            if (motivo != null) {
                HermanoReferencia ref = nombres.get(e.getKey());
                excluidos.add(new ExclusionRemesa(e.getKey(), ref == null ? null : ref.numero(),
                        p != null ? p.titular() : nombre(ref), motivo, e.getValue().size(),
                        e.getValue().stream().map(ReciboRemesable::importe).reduce(BigDecimal.ZERO, BigDecimal::add)));
                continue;
            }
            if (pagadoresExcluidos.contains(e.getKey())) {
                continue;
            }
            SecuenciaAdeudo secuencia = p.mandato().cobrado() || usados.contains(p.mandato().id())
                    ? SecuenciaAdeudo.RCUR : SecuenciaAdeudo.FRST;
            adeudos.add(new Adeudo(p, e.getValue(), secuencia, concepto(entidadNombre, e.getValue()), nombres));
        }
        adeudos.sort(Comparator.comparingInt((Adeudo a) -> a.pagador.numero()).thenComparing(a -> a.pagador.id()));
        excluidos.sort(Comparator.comparing(ExclusionRemesa::pagadorNumero,
                Comparator.nullsLast(Comparator.naturalOrder())));
        int n = adeudos.stream().mapToInt(a -> a.recibos.size()).sum();
        BigDecimal total = adeudos.stream().map(a -> a.importe).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
        return new Plan(adeudos, excluidos, n, total);
    }

    private static MotivoExclusion motivo(PagadorRemesa p) {
        if (p == null || p.iban() == null || p.iban().isBlank()) {
            return MotivoExclusion.SIN_IBAN;
        }
        if (p.mandato() == null) {
            return MotivoExclusion.SIN_MANDATO;
        }
        if (p.mandatoCaducado()) {
            return MotivoExclusion.MANDATO_CADUCADO;
        }
        if (p.cuentaCambiada()) {
            return MotivoExclusion.CUENTA_CAMBIADA;
        }
        if (!Identificadores.esIbanValido(p.iban())) {
            return MotivoExclusion.IBAN_INVALIDO;
        }
        if (CaracteresSepa.texto(p.titular(), 70).isBlank()) {
            return MotivoExclusion.NOMBRE_INVALIDO;
        }
        return null;
    }

    /** Pagadores con recibos devueltos sin resolver (S31): no se les vuelve a cargar hasta que se decida. */
    private Set<UUID> pagadoresConDevueltos(UUID entidad, Set<UUID> pagadores) {
        if (pagadores.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("""
                SELECT DISTINCT pagador_id FROM recibo
                 WHERE entidad_id = :e AND estado = 'DEVUELTO' AND pagador_id IN (:p)""")
                .param("e", entidad).param("p", pagadores).query(UUID.class).list());
    }

    /** Mandatos que ya tienen algún adeudo en una remesa no anulada: su siguiente adeudo es RCUR. */
    private Set<UUID> mandatosConAdeudos(UUID entidad, List<UUID> mandatos) {
        if (mandatos.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("""
                SELECT DISTINCT a.mandato_id FROM remesa_adeudo a
                  JOIN remesa r ON r.entidad_id = a.entidad_id AND r.id = a.remesa_id
                 WHERE a.entidad_id = :e AND r.estado <> 'ANULADA' AND a.mandato_id IN (:m)""")
                .param("e", entidad).param("m", mandatos).query(UUID.class).list());
    }

    /** «Cuotas Entidad. Recibos 2026/000123, 2026/000124 y 3 más», adaptado al juego SEPA y a 140 caracteres. */
    static String concepto(String entidad, List<ReciboRemesable> recibos) {
        StringBuilder numeros = new StringBuilder();
        for (int i = 0; i < Math.min(MAX_RECIBOS_CONCEPTO, recibos.size()); i++) {
            numeros.append(i == 0 ? "" : ", ").append(numeroRecibo(recibos.get(i).ejercicio(), recibos.get(i).numero()));
        }
        if (recibos.size() > MAX_RECIBOS_CONCEPTO) {
            numeros.append(TextosTesoreria.texto("remesa.concepto.mas", recibos.size() - MAX_RECIBOS_CONCEPTO));
        }
        String recibosTexto = TextosTesoreria.texto("remesa.concepto.recibos", numeros.toString());
        String base = TextosTesoreria.texto("remesa.concepto", CaracteresSepa.texto(entidad, 70));
        String completo = CaracteresSepa.texto(base + ". " + recibosTexto, 200);
        return completo.length() <= 140 ? completo : CaracteresSepa.texto(recibosTexto, 140);
    }

    // --- Auxiliares -------------------------------------------------------------------------------

    private record Acreedor(String nombre, String iban, String id) {
        @Override
        public String toString() {
            return "Acreedor";
        }
    }

    private Acreedor acreedor(UUID entidad) {
        DatosEntidad d = entidades.detalle(entidad).map(e -> e.datos()).orElse(null);
        if (d == null || d.nombre() == null || d.nombre().isBlank() || d.iban() == null || d.iban().isBlank()
                || d.acreedorSepa() == null || !CaracteresSepa.esIdentificador(d.acreedorSepa())) {
            return null;
        }
        return new Acreedor(d.nombre(), normalizarIban(d.iban()), d.acreedorSepa());
    }

    private Acreedor acreedorObligatorio(UUID entidad) {
        Acreedor a = acreedor(entidad);
        if (a == null) {
            throw new ExcepcionNegocio(CodigoError.DATOS_ACREEDOR_INCOMPLETOS);
        }
        return a;
    }

    private record Cabecera(String referencia, FormaEnvioRemesa forma, LocalDate fechaCobro, LocalDate hasta,
            EstadoRemesa estado, int adeudos, int recibos, BigDecimal total, Instant creado, Instant cargada,
            Instant anulada, String motivoAnulacion, int devueltos, BigDecimal importeDevuelto, Instant descargada) {
    }

    private Cabecera cabecera(UUID entidad, UUID id, boolean bloquear) {
        return jdbc.sql("""
                SELECT referencia, forma_envio, fecha_cobro, hasta, estado, adeudos, recibos, total, creado, cargada,
                       anulada, motivo_anulacion, devueltos, importe_devuelto, descargada FROM remesa
                 WHERE entidad_id = :e AND id = :id"""
                + (bloquear ? " FOR UPDATE" : ""))
                .param("e", entidad).param("id", id)
                .query((rs, n) -> new Cabecera(rs.getString(1), FormaEnvioRemesa.valueOf(rs.getString(2)),
                        rs.getObject(3, LocalDate.class), rs.getObject(4, LocalDate.class),
                        EstadoRemesa.valueOf(rs.getString(5)), rs.getInt(6), rs.getInt(7), rs.getBigDecimal(8),
                        instante(rs.getTimestamp(9)), instante(rs.getTimestamp(10)), instante(rs.getTimestamp(11)),
                        rs.getString(12), rs.getInt(13), rs.getBigDecimal(14), instante(rs.getTimestamp(15))))
                .optional().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private Cabecera bloquearGenerada(UUID entidad, UUID id) {
        Cabecera c = cabecera(entidad, id, true);
        if (c.estado() != EstadoRemesa.GENERADA) {
            throw new ExcepcionNegocio(CodigoError.REMESA_NO_GENERADA);
        }
        return c;
    }

    private Map<UUID, HermanoReferencia> referencias(Set<UUID> ids) {
        Map<UUID, HermanoReferencia> porId = new HashMap<>();
        if (!ids.isEmpty()) {
            referencias.referencias(ids).forEach(r -> porId.put(r.id(), r));
        }
        return porId;
    }

    static LocalDate fechaMinima(LocalDate hoy) {
        return CalendarioTarget.sumarHabiles(hoy, DIAS_HABILES_MINIMOS);
    }

    private static LocalDate fechaCobroValida(LocalDate fecha) {
        LocalDate hoy = hoy();
        if (fecha.isBefore(fechaMinima(hoy)) || fecha.isAfter(hoy.plusYears(1)) || !CalendarioTarget.esHabil(fecha)) {
            throw new ExcepcionNegocio(CodigoError.FECHA_COBRO_INVALIDA);
        }
        return fecha;
    }

    private static LocalDate hasta(LocalDate fechaCobro, LocalDate hasta) {
        LocalDate fin = fechaCobro.with(TemporalAdjusters.lastDayOfMonth());
        if (hasta == null) {
            return fin;
        }
        if (hasta.isAfter(fechaCobro.plusYears(1))) {
            throw ExcepcionNegocio.campoInvalido("hasta", "La fecha «hasta» no puede pasar de un año tras el cobro.");
        }
        return hasta;
    }

    static String numeroRecibo(int ejercicio, int numero) {
        return String.format(Locale.ROOT, "%d/%06d", ejercicio, numero);
    }

    private static String nombre(HermanoReferencia h) {
        return h == null ? null : (h.nombre() + " " + h.apellido1()
                + (h.apellido2() == null || h.apellido2().isBlank() ? "" : " " + h.apellido2())).trim();
    }

    /** Los cuatro últimos caracteres del IBAN (o los que haya). */
    static String finalIban(String iban) {
        return iban.substring(Math.max(0, iban.length() - 4));
    }

    static String normalizarIban(String iban) {
        return iban.replace(" ", "").toUpperCase(Locale.ROOT);
    }

    private static Instant instante(java.sql.Timestamp t) {
        return t == null ? null : t.toInstant();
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

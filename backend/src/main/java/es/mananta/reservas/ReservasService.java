package es.mananta.reservas;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.MembresiaService;
import es.mananta.acceso.UsuarioService;
import es.mananta.acceso.api.ContactoUsuario;
import es.mananta.calendario.EventosService;
import es.mananta.calendario.api.DatosEvento;
import es.mananta.calendario.api.OrigenEvento;
import es.mananta.calendario.api.VisibilidadEvento;
import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.CuotasCensoService;
import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.HermanoReferencia;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.correo.CorreoNuevo;
import es.mananta.comun.correo.ServicioCorreo;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.reservas.api.DatosResolucionReserva;
import es.mananta.reservas.api.DatosSolicitudReserva;
import es.mananta.reservas.api.EspacioVista;
import es.mananta.reservas.api.EstadoReserva;
import es.mananta.reservas.api.FranjaVista;
import es.mananta.reservas.api.PaginaReservas;
import es.mananta.reservas.api.ReservaVista;
import es.mananta.reservas.api.ResultadoCancelacion;
import es.mananta.reservas.api.TipoFranja;
import es.mananta.reservas.api.TramoOcupado;
import es.mananta.tesoreria.RecibosReservaService;

/**
 * Solicitud y aprobación de reservas (S37). El hermano sale siempre de la ficha vinculada a la sesión y la entidad
 * del contexto validado en el servidor: lo ajeno da el mismo 404 que lo inexistente. Dos reservas aprobadas del
 * mismo espacio no se solapan: se comprueba bajo un bloqueo por espacio y, además, lo impide la restricción de
 * exclusión de la base de datos.
 */
@Service
public class ReservasService {

    static final int MAX_PENDIENTES_POR_HERMANO = 5;
    static final int TAMANO_PAGINA = 50;
    static final int MAX_DIAS_OCUPACION = 62;
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.forLanguageTag("es"));
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    private static final String RECURSO = "reserva";
    /** SQLState de PostgreSQL para una violación de restricción de exclusión. */
    private static final String VIOLACION_EXCLUSION = "23P01";
    private static final Logger LOG = LoggerFactory.getLogger(ReservasService.class);

    private final JdbcClient jdbc;
    private final EspaciosService espacios;
    private final MembresiaService membresias;
    private final UsuarioService usuarios;
    private final CuotasCensoService censo;
    private final ContactosCensoService contactos;
    private final EventosService eventos;
    private final RecibosReservaService recibos;
    private final ServicioCorreo correo;
    private final Auditor auditor;

    ReservasService(JdbcClient jdbc, EspaciosService espacios, MembresiaService membresias, UsuarioService usuarios,
            CuotasCensoService censo, ContactosCensoService contactos, EventosService eventos,
            RecibosReservaService recibos, ServicioCorreo correo, Auditor auditor) {
        this.jdbc = jdbc;
        this.espacios = espacios;
        this.membresias = membresias;
        this.usuarios = usuarios;
        this.censo = censo;
        this.contactos = contactos;
        this.eventos = eventos;
        this.recibos = recibos;
        this.correo = correo;
        this.auditor = auditor;
    }

    // --- Portal del hermano ----------------------------------------------------------------------

    /** Espacios que se pueden pedir (no archivados), con sus franjas y normas. */
    @Transactional(readOnly = true)
    public List<EspacioVista> espaciosDelPortal() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        miFicha();
        return espacios.listar(false).stream().map(e -> espacios.leer(entidad, e.id())).toList();
    }

    /** Tramos ocupados (aprobados) de un espacio entre dos fechas, sin decir de quién. */
    @Transactional(readOnly = true)
    public List<TramoOcupado> ocupacion(UUID espacioId, LocalDate desde, LocalDate hasta) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        miFicha();
        espacioPedible(entidad, espacioId);
        if (desde == null || hasta == null || hasta.isBefore(desde)
                || ChronoUnit.DAYS.between(desde, hasta) >= MAX_DIAS_OCUPACION) {
            throw ExcepcionNegocio.campoInvalido("hasta",
                    "Indica un intervalo de fechas de como mucho " + MAX_DIAS_OCUPACION + " días.");
        }
        return jdbc.sql("""
                SELECT fecha, hora_inicio, hora_fin FROM reserva
                 WHERE entidad_id = :e AND espacio_id = :s AND estado = 'APROBADA'
                   AND inicio < :hasta AND fin > :desde
                 ORDER BY inicio""")
                .param("e", entidad).param("s", espacioId).param("desde", ts(inicioDelDia(desde)))
                .param("hasta", ts(inicioDelDia(hasta.plusDays(1))))
                .query((rs, n) -> new TramoOcupado(rs.getObject("fecha", LocalDate.class), hora(rs, "hora_inicio"),
                        hora(rs, "hora_fin"))).list();
    }

    /** Mis reservas (las de mi ficha), las próximas primero. */
    @Transactional(readOnly = true)
    public List<ReservaVista> mias() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        UUID yo = miFicha();
        return jdbc.sql(SELECT + " WHERE r.entidad_id = :e AND r.hermano_id = :h ORDER BY r.fecha DESC, r.inicio DESC LIMIT 200")
                .param("e", entidad).param("h", yo).query(ReservasService::fila).list().stream()
                .map(f -> vista(f, null, false)).toList();
    }

    /** Pide una reserva. El importe se calcula aquí, con la franja y su coste de este momento. */
    @Transactional
    public ReservaVista solicitar(DatosSolicitudReserva datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        UUID usuario = usuarioDeLaSesion();
        UUID yo = miFicha();
        if (censo.hermanoParaCuota(yo).map(h -> h.estado() != EstadoHermano.ACTIVO).orElse(true)) {
            throw new ExcepcionNegocio(CodigoError.SIN_FICHA, "Solo los hermanos de alta pueden pedir reservas.");
        }
        EspacioVista espacio = espacioPedible(entidad, datos.espacioId());
        FranjaVista franja = espacio.franjas().stream().filter(f -> f.id().equals(datos.franjaId())).findFirst()
                .orElseThrow(() -> ExcepcionNegocio.campoInvalido("franjaId", "Elige una de las franjas del espacio."));
        Tramo tramo = tramo(espacio, franja, datos);
        if (datos.personas() != null && espacio.aforo() != null && datos.personas() > espacio.aforo()) {
            throw ExcepcionNegocio.campoInvalido("personas",
                    "El aforo de «" + espacio.nombre() + "» es de " + espacio.aforo() + " personas.");
        }
        if (espacio.normas() != null && !Boolean.TRUE.equals(datos.aceptaNormas())) {
            throw ExcepcionNegocio.campoInvalido("aceptaNormas", "Para pedir el espacio tienes que aceptar sus normas.");
        }
        // Primero el del hermano (el límite es suyo, en todos los espacios) y luego el del espacio: siempre en este
        // orden, y aprobar solo toma el del espacio, así que no hay interbloqueos (E8).
        espacios.bloqueo("reservas-hermano:" + entidad + ":" + yo);
        bloquearEspacio(espacio.id());
        // Las pendientes con la fecha ya pasada no cuentan: ya no se pueden aprobar (E8).
        long pendientes = jdbc.sql("""
                SELECT count(*) FROM reserva WHERE entidad_id = :e AND hermano_id = :h AND estado = 'PENDIENTE'
                   AND fecha >= :hoy""")
                .param("e", entidad).param("h", yo).param("hoy", LocalDate.now(MADRID)).query(Long.class).single();
        if (pendientes >= MAX_PENDIENTES_POR_HERMANO) {
            throw new ExcepcionNegocio(CodigoError.LIMITE_ALCANZADO, "Ya tienes " + MAX_PENDIENTES_POR_HERMANO
                    + " solicitudes pendientes. Espera a que se resuelvan o cancela alguna.");
        }
        if (chocaConAprobada(entidad, espacio.id(), null, tramo.inicio(), tramo.fin())) {
            throw new ExcepcionNegocio(CodigoError.OCUPADO);
        }
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO reserva (id, entidad_id, espacio_id, franja_id, hermano_id, solicitado_por, fecha,
                       franja_nombre, tipo_franja, hora_inicio, hora_fin, inicio, fin, importe, uso, personas,
                       normas_sha256)
                VALUES (:id, :e, :s, :f, :h, :u, :fecha, :fn, :t, :hi, :hf, :ini, :fin, :imp, :uso, :p, :ns)""")
                .param("id", id).param("e", entidad).param("s", espacio.id()).param("f", franja.id()).param("h", yo)
                .param("u", usuario).param("fecha", datos.fecha()).param("fn", franja.nombre())
                .param("t", franja.tipo().name()).param("hi", sqlHora(tramo.horaInicio()))
                .param("hf", sqlHora(tramo.horaFin())).param("ini", ts(tramo.inicio())).param("fin", ts(tramo.fin()))
                .param("imp", tramo.importe()).param("uso", datos.uso().strip()).param("p", datos.personas())
                .param("ns", espacio.normas() == null ? null : sha256(espacio.normas()))
                .update();
        auditor.registrar("reserva.solicitar", RECURSO, id, Map.of("espacio", espacio.id(), "fecha",
                datos.fecha().toString()));
        return vista(leer(entidad, id), null, false);
    }

    /** El hermano cancela una solicitud suya aún pendiente. */
    @Transactional
    public ReservaVista cancelarMia(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        UUID yo = miFicha();
        Fila r = bloquear(entidad, id);
        if (!r.hermanoId().equals(yo)) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        if (r.estado() != EstadoReserva.PENDIENTE) {
            throw new ExcepcionNegocio(CodigoError.SOLICITUD_RESUELTA,
                    "Solo puedes cancelar solicitudes pendientes. Para anular una aprobada, habla con la entidad.");
        }
        jdbc.sql("""
                UPDATE reserva SET estado = 'CANCELADA', resuelta = now(), resuelta_por = :u, version = version + 1
                 WHERE entidad_id = :e AND id = :id""")
                .param("u", usuarioDeLaSesion()).param("e", entidad).param("id", id).update();
        auditor.registrar("reserva.cancelar_hermano", RECURSO, id, Map.of());
        return vista(leer(entidad, id), null, false);
    }

    // --- Gestión ---------------------------------------------------------------------------------

    /** Reservas de la entidad, filtradas por estado (todas si no se indica); pendientes primero. */
    @Transactional(readOnly = true)
    public PaginaReservas listar(EstadoReserva estado, boolean reciboPorRevisar, int pagina) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        int p = Math.max(0, pagina);
        String donde = " WHERE r.entidad_id = :e" + (estado == null ? "" : " AND r.estado = :st")
                + (reciboPorRevisar ? " AND r.recibo_por_revisar" : "");
        var total = jdbc.sql("SELECT count(*) FROM reserva r" + donde).param("e", entidad);
        var lista = jdbc.sql(SELECT + donde + " " + """
                 ORDER BY CASE r.estado WHEN 'PENDIENTE' THEN 0 ELSE 1 END,
                          CASE WHEN r.estado = 'PENDIENTE' THEN r.inicio END ASC,
                          r.inicio DESC, r.id LIMIT :l OFFSET :o""")
                .param("e", entidad).param("l", TAMANO_PAGINA).param("o", (long) p * TAMANO_PAGINA);
        if (estado != null) {
            total = total.param("st", estado.name());
            lista = lista.param("st", estado.name());
        }
        List<Fila> filas = lista.query(ReservasService::fila).list();
        return new PaginaReservas(vistas(entidad, filas), total.query(Long.class).single(), p, TAMANO_PAGINA);
    }

    /** Cuántas solicitudes hay pendientes (aviso en la pantalla de Reservas). */
    @Transactional(readOnly = true)
    public long pendientes() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return jdbc.sql("SELECT count(*) FROM reserva WHERE entidad_id = :e AND estado = 'PENDIENTE'")
                .param("e", entidad).query(Long.class).single();
    }

    @Transactional(readOnly = true)
    public ReservaVista detalle(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return vistas(entidad, List.of(leer(entidad, id))).getFirst();
    }

    /**
     * Aprueba una solicitud pendiente: vuelve a comprobar el solape bajo bloqueo, emite el recibo si tiene importe
     * (salvo «sin coste»), crea el evento «ocupado» y avisa al hermano.
     */
    @Transactional
    public ReservaVista aprobar(UUID id, DatosResolucionReserva datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        UUID usuario = usuarioDeLaSesion();
        Fila r = pendiente(entidad, id, datos.version());
        bloquearEspacio(r.espacioId());
        comprobarAprobable(entidad, r);
        if (chocaConAprobada(entidad, r.espacioId(), id, r.inicio(), r.fin())) {
            throw new ExcepcionNegocio(CodigoError.OCUPADO,
                    "El espacio ya tiene una reserva aprobada que se solapa con esta. Recházala o cámbiala de fecha.");
        }
        boolean sinCoste = Boolean.TRUE.equals(datos.sinCoste());
        try {
            jdbc.sql("""
                    UPDATE reserva SET estado = 'APROBADA', resuelta = now(), resuelta_por = :u, sin_coste = :sc,
                           version = version + 1
                     WHERE entidad_id = :e AND id = :id""")
                    .param("u", usuario).param("sc", sinCoste && r.importe() != null).param("e", entidad)
                    .param("id", id).update();
        } catch (DataIntegrityViolationException ex) {
            if (esViolacionDeExclusion(ex)) {
                throw new ExcepcionNegocio(CodigoError.OCUPADO);
            }
            throw ex;
        }
        UUID recibo = null;
        if (r.importe() != null && !sinCoste) {
            recibo = recibos.emitir(r.hermanoId(), concepto(r), r.importe(), LocalDate.now(MADRID));
        }
        UUID evento = eventos.crearGestionado(OrigenEvento.RESERVA, id, datosEvento(r));
        jdbc.sql("UPDATE reserva SET recibo_id = :r, evento_id = :ev WHERE entidad_id = :e AND id = :id")
                .param("r", recibo).param("ev", evento).param("e", entidad).param("id", id).update();
        Map<String, Object> detalle = new HashMap<>();
        detalle.put("espacio", r.espacioId());
        detalle.put("fecha", r.fecha().toString());
        detalle.put("recibo", recibo == null ? "" : recibo.toString());
        detalle.put("sinCoste", sinCoste && r.importe() != null);
        detalle.put("importeNoCobrado", sinCoste && r.importe() != null ? r.importe().toPlainString() : "");
        auditor.registrar("reserva.aprobar", RECURSO, id, detalle);
        avisar(r, "reserva.aprobada.asunto", "reserva-aprobada", null,
                recibo == null ? "" : correo.texto("reserva.aprobada.importe", euros(r.importe())));
        return detalle(id);
    }

    /** Rechaza una solicitud pendiente con un motivo, que se envía al hermano. */
    @Transactional
    public ReservaVista rechazar(UUID id, DatosResolucionReserva datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        String motivo = motivoObligatorio(datos.motivo(), "Indica el motivo del rechazo: se lo enviaremos al hermano.");
        Fila r = pendiente(entidad, id, datos.version());
        jdbc.sql("""
                UPDATE reserva SET estado = 'RECHAZADA', motivo = :m, resuelta = now(), resuelta_por = :u,
                       version = version + 1
                 WHERE entidad_id = :e AND id = :id""")
                .param("m", motivo).param("u", usuarioDeLaSesion()).param("e", entidad).param("id", id).update();
        auditor.registrar("reserva.rechazar", RECURSO, id, Map.of("espacio", r.espacioId()));
        avisar(r, "reserva.rechazada.asunto", "reserva-rechazada", motivo, "");
        return detalle(id);
    }

    /**
     * Cancela una reserva aprobada: retira el evento del calendario, anula el recibo si aún se puede y avisa al
     * hermano. Si el recibo tiene cobros o está en una remesa, se deja y se indica para que lo revise Tesorería.
     */
    @Transactional
    public ResultadoCancelacion cancelar(UUID id, DatosResolucionReserva datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        String motivo = motivoObligatorio(datos.motivo(), "Indica el motivo de la cancelación: se lo enviaremos al hermano.");
        Fila r = bloquear(entidad, id);
        comprobarVersion(r, datos.version());
        if (r.estado() != EstadoReserva.APROBADA) {
            throw new ExcepcionNegocio(CodigoError.SOLICITUD_RESUELTA,
                    "Solo se cancelan reservas aprobadas. Una pendiente se rechaza.");
        }
        jdbc.sql("""
                UPDATE reserva SET estado = 'CANCELADA', motivo = :m, resuelta = now(), resuelta_por = :u,
                       evento_id = NULL, version = version + 1
                 WHERE entidad_id = :e AND id = :id""")
                .param("m", motivo).param("u", usuarioDeLaSesion()).param("e", entidad).param("id", id).update();
        if (r.eventoId() != null) {
            eventos.borrarGestionado(r.eventoId(), OrigenEvento.RESERVA, id);
        }
        boolean porRevisar = r.reciboId() != null
                && !recibos.anularSiSePuede(r.reciboId(), correo.texto("reserva.recibo.anulacion", motivo));
        if (porRevisar) {
            jdbc.sql("UPDATE reserva SET recibo_por_revisar = true WHERE entidad_id = :e AND id = :id")
                    .param("e", entidad).param("id", id).update();
        }
        auditor.registrar("reserva.cancelar", RECURSO, id, Map.of("espacio", r.espacioId(), "reciboPorRevisar",
                porRevisar));
        avisar(r, "reserva.cancelada.asunto", "reserva-cancelada", motivo, "");
        return new ResultadoCancelacion(detalle(id), porRevisar);
    }

    /**
     * Tesorería ya ha revisado el recibo de una reserva cancelada (cobros devueltos o recibo sacado de la remesa): se
     * quita la marca. Repetirlo no cambia nada.
     */
    @Transactional
    public ReservaVista marcarReciboRevisado(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Fila r = bloquear(entidad, id);
        if (r.reciboPorRevisar()) {
            jdbc.sql("""
                    UPDATE reserva SET recibo_por_revisar = false, version = version + 1
                     WHERE entidad_id = :e AND id = :id""").param("e", entidad).param("id", id).update();
            auditor.registrar("reserva.recibo_revisado", RECURSO, id, Map.of("recibo", String.valueOf(r.reciboId())));
        }
        return detalle(id);
    }

    // --- Reglas ----------------------------------------------------------------------------------

    private record Tramo(LocalTime horaInicio, LocalTime horaFin, Instant inicio, Instant fin, BigDecimal importe) {
    }

    /** Horario e importe de lo que se pide, comprobando antelación, día de la semana y ventana de la franja. */
    private static Tramo tramo(EspacioVista espacio, FranjaVista franja, DatosSolicitudReserva datos) {
        LocalDate fecha = datos.fecha();
        LocalDate hoy = LocalDate.now(MADRID);
        if (fecha.isBefore(hoy.plusDays(espacio.antelacionMinDias()))) {
            throw ExcepcionNegocio.campoInvalido("fecha", espacio.antelacionMinDias() == 0
                    ? "La fecha no puede ser anterior a hoy."
                    : "Hay que pedirlo con al menos " + espacio.antelacionMinDias() + " días de antelación.");
        }
        if (fecha.isAfter(hoy.plusDays(espacio.antelacionMaxDias()))) {
            throw ExcepcionNegocio.campoInvalido("fecha",
                    "Solo se puede pedir con " + espacio.antelacionMaxDias() + " días de antelación como mucho.");
        }
        if (!franja.dias().contains(fecha.getDayOfWeek().getValue())) {
            throw ExcepcionNegocio.campoInvalido("fecha", "La franja «" + franja.nombre() + "» no se ofrece ese día.");
        }
        return switch (franja.tipo()) {
            case DIA_COMPLETO -> new Tramo(null, null, inicioDelDia(fecha), inicioDelDia(fecha.plusDays(1)),
                    franja.coste());
            case MEDIO_DIA -> noPasado(new Tramo(franja.horaInicio(), franja.horaFin(),
                    instante(fecha, franja.horaInicio(), "fecha"), instante(fecha, franja.horaFin(), "fecha"),
                    franja.coste()), "fecha");
            case HORAS -> noPasado(porHoras(franja, datos), "horaInicio");
        };
    }

    private static Tramo porHoras(FranjaVista franja, DatosSolicitudReserva datos) {
        LocalTime inicio = datos.horaInicio();
        if (inicio == null) {
            throw ExcepcionNegocio.campoInvalido("horaInicio", "Indica la hora a la que empieza.");
        }
        if (datos.horas() == null) {
            throw ExcepcionNegocio.campoInvalido("horas", "Indica cuántas horas.");
        }
        if (inicio.getSecond() != 0 || inicio.getNano() != 0 || inicio.getMinute() % 15 != 0) {
            throw ExcepcionNegocio.campoInvalido("horaInicio", "Las horas van en tramos de 15 minutos.");
        }
        int horas = datos.horas();
        if (horas < franja.duracionMinHoras() || horas > franja.duracionMaxHoras()) {
            throw ExcepcionNegocio.campoInvalido("horas", "En «" + franja.nombre() + "» se reserva de "
                    + franja.duracionMinHoras() + " a " + franja.duracionMaxHoras() + " horas.");
        }
        long finMinutos = inicio.toSecondOfDay() / 60 + horas * 60L;
        if (inicio.isBefore(franja.horaInicio()) || finMinutos > franja.horaFin().toSecondOfDay() / 60) {
            throw ExcepcionNegocio.campoInvalido("horaInicio", "La reserva tiene que caber entre las "
                    + HORA.format(franja.horaInicio()) + " y las " + HORA.format(franja.horaFin()) + ".");
        }
        LocalTime fin = inicio.plusHours(horas);
        BigDecimal importe = franja.coste() == null ? null : franja.coste().multiply(BigDecimal.valueOf(horas));
        return new Tramo(inicio, fin, instante(datos.fecha(), inicio, "horaInicio"),
                instante(datos.fecha(), fin, "horaInicio"), importe);
    }

    /**
     * Lo que pudo cambiar desde que se pidió: la fecha ya pasó, el espacio se archivó o el hermano se dio de baja. En
     * esos casos no se aprueba ni se emite recibo (E8).
     */
    private void comprobarAprobable(UUID entidad, Fila r) {
        if (r.fecha().isBefore(LocalDate.now(MADRID))) {
            throw new ExcepcionNegocio(CodigoError.RESERVA_NO_APROBABLE,
                    "La fecha de esta solicitud ya ha pasado. Recházala indicando el motivo.");
        }
        if (espacios.leer(entidad, r.espacioId()).archivado()) {
            throw new ExcepcionNegocio(CodigoError.RESERVA_NO_APROBABLE,
                    "El espacio está archivado. Recupéralo o rechaza la solicitud.");
        }
        if (censo.hermanoParaCuota(r.hermanoId()).map(h -> h.estado() != EstadoHermano.ACTIVO).orElse(true)) {
            throw new ExcepcionNegocio(CodigoError.RESERVA_NO_APROBABLE,
                    "El hermano ya no está de alta. Rechaza la solicitud indicando el motivo.");
        }
    }

    private static boolean esViolacionDeExclusion(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof java.sql.SQLException sql && VIOLACION_EXCLUSION.equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    private boolean chocaConAprobada(UUID entidad, UUID espacio, UUID excepto, Instant inicio, Instant fin) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM reserva WHERE entidad_id = :e AND espacio_id = :s AND estado = 'APROBADA'
                   AND inicio < :fin AND fin > :ini AND (CAST(:x AS UUID) IS NULL OR id <> :x))""")
                .param("e", entidad).param("s", espacio).param("ini", ts(inicio)).param("fin", ts(fin)).param("x", excepto)
                .query(Boolean.class).single();
    }

    /** Serializa solicitudes, aprobaciones y borrados del mismo espacio (la exclusión de la BD es la red de seguridad). */
    private void bloquearEspacio(UUID espacio) {
        espacios.bloquearReservas(espacio);
    }

    private EspacioVista espacioPedible(UUID entidad, UUID id) {
        EspacioVista espacio = espacios.leer(entidad, id);
        if (espacio.archivado()) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        return espacio;
    }

    private UUID miFicha() {
        return membresias.hermanoDeLaSesion().orElseThrow(() -> new ExcepcionNegocio(CodigoError.SIN_FICHA));
    }

    private static UUID usuarioDeLaSesion() {
        return ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
    }

    private Fila pendiente(UUID entidad, UUID id, Long version) {
        Fila r = bloquear(entidad, id);
        comprobarVersion(r, version);
        if (r.estado() != EstadoReserva.PENDIENTE) {
            throw new ExcepcionNegocio(CodigoError.SOLICITUD_RESUELTA);
        }
        return r;
    }

    private static void comprobarVersion(Fila r, Long version) {
        if (version == null || version != r.version()) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO,
                    "Otra persona ha cambiado esta reserva. Recarga la página y vuelve a intentarlo.");
        }
    }

    private static String motivoObligatorio(String motivo, String mensaje) {
        if (motivo == null || motivo.isBlank()) {
            throw ExcepcionNegocio.campoInvalido("motivo", mensaje);
        }
        return motivo.strip();
    }

    // --- Lectura ---------------------------------------------------------------------------------

    private record Fila(UUID id, UUID espacioId, String espacioNombre, UUID hermanoId, UUID solicitadoPor,
            LocalDate fecha, String franjaNombre, TipoFranja tipo, LocalTime horaInicio, LocalTime horaFin,
            Instant inicio, Instant fin, BigDecimal importe, String uso, Integer personas, EstadoReserva estado,
            String motivo, boolean sinCoste, Instant creado, Instant resuelta, UUID reciboId, UUID eventoId,
            boolean choca, boolean reciboPorRevisar, long version) {
    }

    private static final String SELECT = """
            SELECT r.id, r.espacio_id, s.nombre AS espacio_nombre, r.hermano_id, r.solicitado_por, r.fecha,
                   r.franja_nombre, r.tipo_franja, r.hora_inicio, r.hora_fin, r.inicio, r.fin, r.importe, r.uso,
                   r.personas, r.estado, r.motivo, r.sin_coste, r.creado, r.resuelta, r.recibo_id, r.evento_id,
                   r.version, r.recibo_por_revisar,
                   (r.estado = 'PENDIENTE' AND EXISTS (SELECT 1 FROM reserva o WHERE o.entidad_id = r.entidad_id
                       AND o.espacio_id = r.espacio_id AND o.estado = 'APROBADA' AND o.inicio < r.fin
                       AND o.fin > r.inicio)) AS choca
              FROM reserva r JOIN espacio s ON s.entidad_id = r.entidad_id AND s.id = r.espacio_id""";

    private static Fila fila(ResultSet rs, int n) throws SQLException {
        return new Fila(rs.getObject("id", UUID.class), rs.getObject("espacio_id", UUID.class),
                rs.getString("espacio_nombre"), rs.getObject("hermano_id", UUID.class),
                rs.getObject("solicitado_por", UUID.class), rs.getObject("fecha", LocalDate.class),
                rs.getString("franja_nombre"), TipoFranja.valueOf(rs.getString("tipo_franja")), hora(rs, "hora_inicio"),
                hora(rs, "hora_fin"), rs.getTimestamp("inicio").toInstant(), rs.getTimestamp("fin").toInstant(),
                rs.getBigDecimal("importe"), rs.getString("uso"), rs.getObject("personas", Integer.class),
                EstadoReserva.valueOf(rs.getString("estado")), rs.getString("motivo"), rs.getBoolean("sin_coste"),
                rs.getTimestamp("creado").toInstant(),
                rs.getTimestamp("resuelta") == null ? null : rs.getTimestamp("resuelta").toInstant(),
                rs.getObject("recibo_id", UUID.class), rs.getObject("evento_id", UUID.class), rs.getBoolean("choca"),
                rs.getBoolean("recibo_por_revisar"), rs.getLong("version"));
    }

    private Fila leer(UUID entidad, UUID id) {
        return jdbc.sql(SELECT + " WHERE r.entidad_id = :e AND r.id = :id").param("e", entidad).param("id", id)
                .query(ReservasService::fila).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private Fila bloquear(UUID entidad, UUID id) {
        jdbc.sql("SELECT id FROM reserva WHERE entidad_id = :e AND id = :id FOR UPDATE").param("e", entidad)
                .param("id", id).query(UUID.class).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        return leer(entidad, id);
    }

    private List<ReservaVista> vistas(UUID entidad, List<Fila> filas) {
        Map<UUID, HermanoReferencia> hermanos = contactos
                .referencias(filas.stream().map(Fila::hermanoId).distinct().toList()).stream()
                .collect(Collectors.toMap(HermanoReferencia::id, Function.identity(), (a, b) -> a));
        List<ReservaVista> vistas = new ArrayList<>();
        for (Fila f : filas) {
            vistas.add(vista(f, hermanos.get(f.hermanoId()), f.choca()));
        }
        return vistas;
    }

    private static ReservaVista vista(Fila f, HermanoReferencia h, boolean choca) {
        return new ReservaVista(f.id(), f.espacioId(), f.espacioNombre(), f.franjaNombre(), f.tipo(), f.fecha(),
                f.horaInicio(), f.horaFin(), f.importe(), f.uso(), f.personas(), f.estado(), f.motivo(), f.sinCoste(),
                h == null ? null : f.hermanoId(), h == null ? null : h.numero(), h == null ? null : nombre(h),
                f.creado(), f.resuelta(), f.reciboId(), choca,
                h != null && f.reciboPorRevisar(), f.version());
    }

    private static String nombre(HermanoReferencia h) {
        return (h.nombre() + " " + h.apellido1() + (h.apellido2() == null || h.apellido2().isBlank() ? ""
                : " " + h.apellido2())).trim();
    }

    // --- Calendario, recibo y correo -------------------------------------------------------------

    /** Evento «ocupado» sin datos de quien reserva ni del uso. */
    private DatosEvento datosEvento(Fila r) {
        String titulo = correo.texto("reserva.evento.titulo", r.espacioNombre());
        boolean todoElDia = r.horaInicio() == null;
        return new DatosEvento(titulo, null, r.fecha(), r.horaInicio(), r.fecha(), r.horaFin(), todoElDia,
                r.espacioNombre(), null, VisibilidadEvento.TODOS);
    }

    private String concepto(Fila r) {
        String texto = correo.texto("reserva.recibo.concepto", r.espacioNombre(), FECHA.format(r.fecha()), franja(r));
        return texto.length() <= 200 ? texto : texto.substring(0, 200);
    }

    private static String franja(Fila r) {
        return r.tipo() == TipoFranja.HORAS
                ? HORA.format(r.horaInicio()) + "–" + HORA.format(r.horaFin())
                : r.franjaNombre();
    }

    private void avisar(Fila r, String asunto, String plantilla, String motivo, String importe) {
        // A quien tiene hoy el acceso vinculado a la ficha, no a quien la pidió (pudo desvincularse) (E8).
        ContactoUsuario usuario = membresias.usuarioVinculadoA(r.hermanoId()).flatMap(usuarios::contacto).orElse(null);
        if (usuario == null || usuario.email() == null) {
            return;
        }
        String textoAsunto = correo.texto(asunto, r.espacioNombre());
        // Un aviso que no se puede encolar no debe deshacer la resolución: se comprueba antes y se registra sin datos
        // personales (E8).
        if (!ServicioCorreo.direccionValida(usuario.email()) || textoAsunto.chars().anyMatch(Character::isISOControl)) {
            LOG.warn("Aviso de la reserva {} sin enviar: dirección o asunto no válidos", r.id());
            return;
        }
        Map<String, Object> variables = new HashMap<>();
        variables.put("nombrePersona", usuario.nombre() == null ? "" : usuario.nombre());
        variables.put("espacio", r.espacioNombre());
        variables.put("fecha", FECHA.format(r.fecha()));
        variables.put("franja", franja(r));
        variables.put("motivo", motivo == null ? "" : motivo);
        variables.put("importe", importe);
        correo.encolar(new CorreoNuevo(usuario.email(), textoAsunto, plantilla, variables));
    }

    private static String euros(BigDecimal importe) {
        return String.format(Locale.forLanguageTag("es"), "%,.2f €", importe);
    }

    // --- Fechas ----------------------------------------------------------------------------------

    private static java.time.OffsetDateTime ts(Instant instante) {
        return instante.atOffset(java.time.ZoneOffset.UTC);
    }

    private static Instant inicioDelDia(LocalDate dia) {
        return dia.atStartOfDay(MADRID).toInstant();
    }

    /**
     * Instante de una hora de Madrid. La hora que no existe (marzo) o que se repite (octubre) por el cambio de hora se
     * rechaza con 422: antes daba 500 o un tramo de otra duración (E8).
     */
    private static Instant instante(LocalDate dia, LocalTime hora, String campo) {
        if (MADRID.getRules().getValidOffsets(dia.atTime(hora)).size() != 1) {
            throw ExcepcionNegocio.campoInvalido(campo,
                    "Ese día cambia la hora y las " + HORA.format(hora) + " no existen o se repiten. Elige otro horario.");
        }
        return ZonedDateTime.of(dia, hora, MADRID).toInstant();
    }

    /** Hoy, con antelación mínima 0, no se puede pedir un tramo que ya ha empezado (E8). */
    private static Tramo noPasado(Tramo tramo, String campo) {
        if (tramo.inicio().isBefore(Instant.now())) {
            throw ExcepcionNegocio.campoInvalido(campo, "Esa hora ya ha pasado. Elige otro horario.");
        }
        return tramo;
    }

    private static String sha256(String texto) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(texto.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static LocalTime hora(ResultSet rs, String columna) throws SQLException {
        Time t = rs.getTime(columna);
        return t == null ? null : t.toLocalTime();
    }

    private static Time sqlHora(LocalTime hora) {
        return hora == null ? null : Time.valueOf(hora);
    }
}

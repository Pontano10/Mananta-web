package es.mananta.calendario;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.calendario.api.DatosEvento;
import es.mananta.calendario.api.EventoVista;
import es.mananta.calendario.api.OrigenEvento;
import es.mananta.calendario.api.TipoActoResumen;
import es.mananta.calendario.api.VisibilidadEvento;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;

/**
 * Gestión del calendario (S22): crear, cambiar, cancelar, reactivar y borrar eventos de la entidad activa.
 * Las fechas llegan y salen en hora de Madrid y se guardan en UTC. Un evento de otra entidad no se
 * encuentra ({@code 404}).
 */
@Service
public class EventosService {

    static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    static final int MAX_DIAS_RANGO = 100;
    static final Duration MAX_DURACION = Duration.ofDays(31);
    private static final String RECURSO = "evento";

    private final EventoRepository eventos;
    private final TipoActoRepository actos;
    private final Auditor auditor;

    EventosService(EventoRepository eventos, TipoActoRepository actos, Auditor auditor) {
        this.eventos = eventos;
        this.actos = actos;
        this.auditor = auditor;
    }

    // --- Consulta --------------------------------------------------------------------------------

    /** Todos los eventos de la entidad que se solapan con los días [desde, hasta], también los «solo cargos». */
    @Transactional(readOnly = true)
    public List<EventoVista> enRango(LocalDate desde, LocalDate hasta) {
        return enRango(desde, hasta, true);
    }

    @Transactional(readOnly = true)
    public EventoVista detalle(UUID id) {
        return vistas(List.of(obligatorio(id))).get(0);
    }

    /** Actos propios para elegir en el formulario del evento. */
    @Transactional(readOnly = true)
    public List<TipoActoResumen> tiposActo() {
        ContextoEntidad.entidadActivaObligatoria();
        return actos.findAllByOrderByOrdenAscNombreAsc().stream().map(TipoActo::resumen).toList();
    }

    List<EventoVista> enRango(LocalDate desde, LocalDate hasta, boolean conCargo) {
        ContextoEntidad.entidadActivaObligatoria();
        if (desde == null || hasta == null) {
            throw ExcepcionNegocio.campoInvalido(desde == null ? "desde" : "hasta", "Indica el rango de fechas.");
        }
        if (hasta.isBefore(desde)) {
            throw ExcepcionNegocio.campoInvalido("hasta", "La fecha final no puede ser anterior a la inicial.");
        }
        if (ChronoUnit.DAYS.between(desde, hasta) + 1 > MAX_DIAS_RANGO) {
            throw ExcepcionNegocio.campoInvalido("hasta", "Consulta como mucho " + MAX_DIAS_RANGO + " días de una vez.");
        }
        return vistas(eventos.enRango(inicioDelDia(desde), inicioDelDia(hasta.plusDays(1)), conCargo));
    }

    // --- Edición ---------------------------------------------------------------------------------

    @Transactional
    public EventoVista crear(DatosEvento datos) {
        ContextoEntidad.entidadActivaObligatoria();
        Evento evento = new Evento(quien());
        aplicar(evento, datos);
        evento = eventos.saveAndFlush(evento);
        auditor.registrar("evento.crear", RECURSO, evento.getId(), Map.of("titulo", evento.getTitulo()));
        return vistas(List.of(evento)).get(0);
    }

    @Transactional
    public EventoVista actualizar(UUID id, DatosEvento datos) {
        Evento evento = manual(id);
        aplicar(evento, datos);
        evento = eventos.saveAndFlush(evento);
        auditor.registrar("evento.editar", RECURSO, evento.getId(), Map.of("titulo", evento.getTitulo()));
        return vistas(List.of(evento)).get(0);
    }

    /** Cancela (o reactiva) el evento: sigue en el calendario, marcado como cancelado. */
    @Transactional
    public EventoVista cancelar(UUID id, boolean cancelar) {
        Evento evento = manual(id);
        if (evento.isCancelado() == cancelar) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        evento.cancelar(cancelar, quien());
        evento = eventos.saveAndFlush(evento);
        auditor.registrar(cancelar ? "evento.cancelar" : "evento.reactivar", RECURSO, evento.getId(),
                Map.of("titulo", evento.getTitulo()));
        return vistas(List.of(evento)).get(0);
    }

    @Transactional
    public void borrar(UUID id) {
        Evento evento = manual(id);
        eventos.delete(evento);
        eventos.flush();
        auditor.registrar("evento.borrar", RECURSO, id, Map.of("titulo", evento.getTitulo()));
    }

    // --- Eventos de otros módulos (S24) ----------------------------------------------------------

    /**
     * Crea un evento ligado a su origen (p. ej. una convocatoria). Solo se cambia, cancela o reactiva con
     * los métodos «gestionado»; desde el calendario da {@code 409 gestionado_por_convocatoria}.
     */
    @Transactional
    public UUID crearGestionado(OrigenEvento origen, UUID origenId, DatosEvento datos) {
        ContextoEntidad.entidadActivaObligatoria();
        if (origen == OrigenEvento.MANUAL || origenId == null) {
            throw new IllegalArgumentException("Un evento gestionado necesita origen e id");
        }
        Evento evento = new Evento(quien(), origen, origenId);
        aplicar(evento, datos);
        evento = eventos.saveAndFlush(evento);
        auditor.registrar("evento.crear", RECURSO, evento.getId(), Map.of("titulo", evento.getTitulo(),
                "origen", origen));
        return evento.getId();
    }

    /** Cambia un evento gestionado por su origen. */
    @Transactional
    public void actualizarGestionado(UUID id, OrigenEvento origen, UUID origenId, DatosEvento datos) {
        Evento evento = gestionado(id, origen, origenId);
        aplicar(evento, datos);
        eventos.saveAndFlush(evento);
    }

    /** Cancela o reactiva un evento gestionado por su origen (sin error si ya estaba así). */
    @Transactional
    public void cancelarGestionado(UUID id, OrigenEvento origen, UUID origenId, boolean cancelar) {
        Evento evento = gestionado(id, origen, origenId);
        if (evento.isCancelado() != cancelar) {
            evento.cancelar(cancelar, quien());
            eventos.saveAndFlush(evento);
        }
    }

    /** Retira un evento gestionado por su origen (S37: al cancelar una reserva aprobada). */
    @Transactional
    public void borrarGestionado(UUID id, OrigenEvento origen, UUID origenId) {
        Evento evento = gestionado(id, origen, origenId);
        eventos.delete(evento);
        eventos.flush();
        auditor.registrar("evento.borrar", RECURSO, id, Map.of("titulo", evento.getTitulo(), "origen", origen));
    }

    // --- Apoyo -----------------------------------------------------------------------------------

    List<EventoVista> vistas(List<Evento> lista) {
        Map<UUID, TipoActoResumen> tipos = lista.stream().anyMatch(e -> e.getTipoActoId() != null)
                ? actos.findAllByOrderByOrdenAscNombreAsc().stream()
                        .collect(Collectors.toMap(TipoActo::getId, TipoActo::resumen, (a, b) -> a, LinkedHashMap::new))
                : Map.of();
        return lista.stream().map(e -> vista(e, tipos)).toList();
    }

    static EventoVista vista(Evento e, Map<UUID, TipoActoResumen> tipos) {
        ZonedDateTime inicio = e.getInicio().atZone(MADRID);
        ZonedDateTime fin = e.getFin().atZone(MADRID);
        TipoActoResumen tipo = e.getTipoActoId() == null ? null : tipos.get(e.getTipoActoId());
        if (e.isTodoElDia()) {
            return new EventoVista(e.getId(), e.getTitulo(), tipo, e.getInicio(), e.getFin(), true,
                    inicio.toLocalDate(), null, fin.toLocalDate().minusDays(1), null, e.getLugar(),
                    e.getDescripcion(), e.getVisibilidad(), e.isCancelado(), e.getOrigen(), e.getOrigenId());
        }
        boolean sinFin = e.getFin().equals(e.getInicio());
        return new EventoVista(e.getId(), e.getTitulo(), tipo, e.getInicio(), e.getFin(), false,
                inicio.toLocalDate(), inicio.toLocalTime(), fin.toLocalDate(), sinFin ? null : fin.toLocalTime(),
                e.getLugar(), e.getDescripcion(), e.getVisibilidad(), e.isCancelado(), e.getOrigen(), e.getOrigenId());
    }

    private void aplicar(Evento evento, DatosEvento datos) {
        String titulo = datos.titulo().strip();
        LocalDate fechaFin = datos.fechaFin() == null ? datos.fechaInicio() : datos.fechaFin();
        if (fechaFin.isBefore(datos.fechaInicio())) {
            throw ExcepcionNegocio.campoInvalido("fechaFin", "El evento no puede terminar antes de empezar.");
        }
        Instant inicio;
        Instant fin;
        if (datos.todoElDia()) {
            inicio = inicioDelDia(datos.fechaInicio());
            fin = inicioDelDia(fechaFin.plusDays(1));
        } else {
            if (datos.horaInicio() == null) {
                throw ExcepcionNegocio.campoInvalido("horaInicio", "Indica la hora de inicio o marca «Todo el día».");
            }
            inicio = ZonedDateTime.of(datos.fechaInicio(), datos.horaInicio(), MADRID).toInstant();
            if (datos.horaFin() == null) {
                if (!fechaFin.equals(datos.fechaInicio())) {
                    throw ExcepcionNegocio.campoInvalido("horaFin", "Indica la hora a la que termina.");
                }
                fin = inicio;
            } else {
                fin = ZonedDateTime.of(fechaFin, datos.horaFin(), MADRID).toInstant();
                if (!fin.isAfter(inicio)) {
                    throw ExcepcionNegocio.campoInvalido("horaFin", "La hora de fin tiene que ser posterior al inicio.");
                }
            }
        }
        if (Duration.between(inicio, fin).compareTo(MAX_DURACION) > 0) {
            throw ExcepcionNegocio.campoInvalido("fechaFin", "Un evento puede durar como mucho 31 días.");
        }
        if (datos.tipoActoId() != null && actos.findById(datos.tipoActoId()).isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("tipoActoId", "El tipo de acto elegido no existe.");
        }
        VisibilidadEvento visibilidad = datos.visibilidad() == null ? VisibilidadEvento.TODOS : datos.visibilidad();
        evento.cambiar(titulo, datos.tipoActoId(), inicio, fin, datos.todoElDia(), limpio(datos.lugar()),
                limpio(datos.descripcion()), visibilidad, quien());
    }

    private static String limpio(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }

    static Instant inicioDelDia(LocalDate dia) {
        return dia.atStartOfDay(MADRID).toInstant();
    }

    /** Un evento creado en el calendario. Si lo creó otro módulo, {@code 409 gestionado_por_convocatoria}. */
    private Evento manual(UUID id) {
        Evento evento = obligatorio(id);
        if (evento.getOrigen() == OrigenEvento.RESERVA) {
            throw new ExcepcionNegocio(CodigoError.GESTIONADO_POR_RESERVA);
        }
        if (evento.getOrigen() != OrigenEvento.MANUAL) {
            throw new ExcepcionNegocio(CodigoError.GESTIONADO_POR_CONVOCATORIA);
        }
        return evento;
    }

    private Evento gestionado(UUID id, OrigenEvento origen, UUID origenId) {
        Evento evento = obligatorio(id);
        if (evento.getOrigen() != origen || !origenId.equals(evento.getOrigenId())) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        return evento;
    }

    private Evento obligatorio(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return eventos.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static UUID quien() {
        return ContextoEntidad.usuario()
                .orElseThrow(() -> new IllegalStateException("El calendario exige una persona en el contexto"));
    }
}

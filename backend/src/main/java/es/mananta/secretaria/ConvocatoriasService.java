package es.mananta.secretaria;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.MembresiaService;
import es.mananta.acceso.PerfilService;
import es.mananta.acceso.api.PerfilResumen;
import es.mananta.acceso.api.PersonaConPerfil;
import es.mananta.calendario.EventosService;
import es.mananta.calendario.api.DatosEvento;
import es.mananta.calendario.api.OrigenEvento;
import es.mananta.calendario.api.TipoActoResumen;
import es.mananta.calendario.api.VisibilidadEvento;
import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.api.FichaContacto;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.secretaria.api.AlcanceConvocatoria;
import es.mananta.secretaria.api.Asistencia;
import es.mananta.secretaria.api.ConvocadoVista;
import es.mananta.secretaria.api.ConvocatoriaDetalle;
import es.mananta.secretaria.api.ConvocatoriaResumen;
import es.mananta.secretaria.api.DatosConvocatoria;
import es.mananta.secretaria.api.DestinoConvocatoria;
import es.mananta.secretaria.api.EstadoConvocatoria;
import es.mananta.secretaria.api.PaginaConvocatorias;
import es.mananta.secretaria.api.QuorumVista;
import es.mananta.secretaria.api.ResultadoEnvio;

/**
 * Convocatorias de juntas y asambleas (S24): redactar, convocar (foto de los convocados, correo y evento en
 * el calendario), reenviar sin duplicar, avisar de cambios, añadir convocados, cancelar y borrar borradores.
 * Las operaciones que envían correo bloquean la convocatoria, así que dos a la vez van una tras otra.
 */
@Service
public class ConvocatoriasService {

    static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    static final int TAMANO_PAGINA = 50;
    static final int MAX_PUNTOS = 30;
    static final int MAX_TEXTO_PUNTO = 500;
    static final int ENVIOS_POR_MINUTO = 10;
    static final int MAX_DESCRIPCION_EVENTO = 2000;
    private static final String RECURSO = "convocatoria";
    private static final List<String> ACCIONES_DE_ENVIO = List.of("convocatoria.convocar", "convocatoria.reenviar",
            "convocatoria.avisar_cambio", "convocatoria.cancelar");

    private final ConvocatoriaRepository convocatorias;
    private final ConvocatoriaPuntoRepository puntos;
    private final ConvocatoriaDestinatarioRepository destinatarios;
    private final ConvocadoRepository convocados;
    private final AvisoConvocatoria aviso;
    private final EventosService eventos;
    private final PerfilService perfiles;
    private final MembresiaService membresias;
    private final ContactosCensoService censo;
    private final Auditor auditor;
    private final ActaRepository actas;

    ConvocatoriasService(ConvocatoriaRepository convocatorias, ConvocatoriaPuntoRepository puntos,
            ConvocatoriaDestinatarioRepository destinatarios, ConvocadoRepository convocados,
            AvisoConvocatoria aviso, EventosService eventos, PerfilService perfiles, MembresiaService membresias,
            ContactosCensoService censo, Auditor auditor, ActaRepository actas) {
        this.convocatorias = convocatorias;
        this.puntos = puntos;
        this.destinatarios = destinatarios;
        this.convocados = convocados;
        this.aviso = aviso;
        this.eventos = eventos;
        this.perfiles = perfiles;
        this.membresias = membresias;
        this.censo = censo;
        this.auditor = auditor;
        this.actas = actas;
    }

    static LocalDate hoy() {
        return LocalDate.now(MADRID);
    }

    // --- Consulta --------------------------------------------------------------------------------

    /** Convocatorias de la entidad activa, de 50 en 50, de la más reciente a la más antigua. */
    @Transactional(readOnly = true)
    public PaginaConvocatorias listar(EstadoConvocatoria estado, Integer anio, int pagina) {
        ContextoEntidad.entidadActivaObligatoria();
        if (anio != null && (anio < 2000 || anio > 2100)) {
            throw ExcepcionNegocio.campoInvalido("anio", "El año no es válido.");
        }
        int desde = Math.max(pagina, 0);
        Instant inicio = anio == null ? Instant.EPOCH : LocalDate.of(anio, 1, 1).atStartOfDay(MADRID).toInstant();
        Instant fin = anio == null ? Instant.parse("9999-01-01T00:00:00Z")
                : LocalDate.of(anio + 1, 1, 1).atStartOfDay(MADRID).toInstant();
        Pageable orden = PageRequest.of(desde, TAMANO_PAGINA, Sort.by(Sort.Order.desc("primera"), Sort.Order.asc("id")));
        Page<Convocatoria> resultado = estado == null
                ? convocatorias.findByPrimeraGreaterThanEqualAndPrimeraLessThan(inicio, fin, orden)
                : convocatorias.findByEstadoAndPrimeraGreaterThanEqualAndPrimeraLessThan(estado, inicio, fin, orden);
        Map<UUID, int[]> cuentas = contar(resultado.getContent().stream().map(Convocatoria::getId).toList());
        Map<UUID, TipoActoResumen> tipos = tipos();
        List<ConvocatoriaResumen> elementos = resultado.getContent().stream().map(c -> {
            ZonedDateTime primera = c.getPrimera().atZone(MADRID);
            int[] cuenta = cuentas.getOrDefault(c.getId(), new int[2]);
            return new ConvocatoriaResumen(c.getId(), c.getTitulo(), tipos.get(c.getTipoActoId()),
                    primera.toLocalDate(), primera.toLocalTime(), horaSegunda(c), c.getPrimera(), c.getLugar(),
                    c.getEstado(), c.getDestino(), cuenta[0], cuenta[1]);
        }).toList();
        return new PaginaConvocatorias(elementos, desde, TAMANO_PAGINA, resultado.getTotalElements());
    }

    @Transactional(readOnly = true)
    public ConvocatoriaDetalle detalle(UUID id) {
        return detalle(obligatoria(id));
    }

    /** Convocados con su confirmación, su asistencia y si ya recibieron la convocatoria. */
    @Transactional(readOnly = true)
    public List<ConvocadoVista> convocados(UUID id) {
        Convocatoria c = obligatoria(id);
        List<Convocado> lista = convocados.deLaConvocatoria(c.getId());
        Map<UUID, AvisoConvocatoria.Direccion> direcciones = aviso.direcciones(lista);
        Map<String, Instant> enviados = aviso.enviados(c.getId(), AvisoConvocatoria.CONVOCATORIA);
        return lista.stream().map(v -> {
            AvisoConvocatoria.Direccion d = direcciones.get(v.getId());
            return new ConvocadoVista(v.getId(), v.getHermanoId(), v.getNumero(), v.getNombre(), d != null,
                    d == null ? null : enviados.get(d.huella()), v.getConfirmacion(), v.getAsistencia());
        }).toList();
    }

    /**
     * A cuántos llega. En borrador, con los destinatarios de hoy; después, con los convocados. «Pendientes» son
     * los correos distintos que aún no han recibido la convocatoria.
     */
    @Transactional(readOnly = true)
    public AlcanceConvocatoria alcance(UUID id) {
        Convocatoria c = obligatoria(id);
        List<Convocado> lista = c.getEstado() == EstadoConvocatoria.BORRADOR ? previstos(c) : convocados.deLaConvocatoria(id);
        Map<UUID, AvisoConvocatoria.Direccion> direcciones = aviso.direcciones(lista);
        Set<String> correos = direcciones.values().stream().map(AvisoConvocatoria.Direccion::huella)
                .collect(Collectors.toSet());
        Set<String> enviados = aviso.enviados(c.getId(), AvisoConvocatoria.CONVOCATORIA).keySet();
        int pendientes = (int) correos.stream().filter(h -> !enviados.contains(h)).count();
        return new AlcanceConvocatoria(lista.size(), correos.size(), lista.size() - direcciones.size(), pendientes);
    }

    // --- Redacción -------------------------------------------------------------------------------

    @Transactional
    public ConvocatoriaDetalle crear(DatosConvocatoria datos) {
        ContextoEntidad.entidadActivaObligatoria();
        Limpios limpios = validar(datos);
        Convocatoria c = new Convocatoria(quien());
        c.cambiar(datos.tipoActoId(), limpios.titulo(), datos.destino(), quien());
        c.cambiarCita(limpios.primera(), limpios.segunda(), limpios.lugar(), limpios.observaciones(), quien());
        c = convocatorias.saveAndFlush(c);
        guardarPuntos(c.getId(), limpios.puntos());
        guardarSeleccion(c.getId(), limpios);
        auditor.registrar("convocatoria.crear", RECURSO, c.getId(), Map.of("destino", datos.destino()));
        return detalle(c);
    }

    /**
     * Cambia la convocatoria. En borrador, todo. Convocada, solo fecha, horas, lugar y observaciones (el
     * evento del calendario se actualiza); cambiar lo demás da {@code 409 estado_no_valido}. Celebrada o
     * cancelada no se cambia.
     */
    @Transactional
    public ConvocatoriaDetalle actualizar(UUID id, DatosConvocatoria datos) {
        Convocatoria c = bloqueada(id);
        Limpios limpios = validar(datos);
        switch (c.getEstado()) {
            case BORRADOR -> {
                c.cambiar(datos.tipoActoId(), limpios.titulo(), datos.destino(), quien());
                c.cambiarCita(limpios.primera(), limpios.segunda(), limpios.lugar(), limpios.observaciones(), quien());
                c = convocatorias.saveAndFlush(c);
                puntos.deleteAllInBatch(puntos.findByConvocatoriaIdOrderByOrden(id));
                puntos.flush();
                guardarPuntos(id, limpios.puntos());
                destinatarios.deleteAllInBatch(destinatarios.findByConvocatoriaId(id));
                guardarSeleccion(id, limpios);
            }
            case CONVOCADA -> {
                Seleccion actual = seleccion(id);
                boolean mismoFondo = c.getTipoActoId().equals(datos.tipoActoId())
                        && c.getTitulo().equals(limpios.titulo()) && c.getDestino() == datos.destino()
                        && textosPuntos(id).equals(limpios.puntos())
                        && Set.copyOf(actual.perfiles()).equals(Set.copyOf(limpios.perfiles()))
                        && Set.copyOf(actual.hermanos()).equals(Set.copyOf(limpios.hermanos()));
                if (!mismoFondo) {
                    throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
                }
                if (!limpios.primera().isAfter(Instant.now())) {
                    throw ExcepcionNegocio.campoInvalido("fecha", "La reunión no puede ser en el pasado.");
                }
                c.cambiarCita(limpios.primera(), limpios.segunda(), limpios.lugar(), limpios.observaciones(), quien());
                c = convocatorias.saveAndFlush(c);
                eventos.actualizarGestionado(c.getEventoId(), OrigenEvento.CONVOCATORIA, c.getId(),
                        datosEvento(c, limpios.puntos()));
            }
            default -> throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        auditor.registrar("convocatoria.editar", RECURSO, id, Map.of("estado", c.getEstado()));
        return detalle(c);
    }

    /** Borra un borrador. Una convocatoria ya enviada no se borra: {@code 409 estado_no_valido} (se cancela). */
    @Transactional
    public void borrar(UUID id) {
        Convocatoria c = bloqueada(id);
        if (c.getEstado() != EstadoConvocatoria.BORRADOR) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        puntos.deleteAllInBatch(puntos.findByConvocatoriaIdOrderByOrden(id));
        destinatarios.deleteAllInBatch(destinatarios.findByConvocatoriaId(id));
        convocatorias.delete(c);
        convocatorias.flush();
        auditor.registrar("convocatoria.borrar", RECURSO, id, Map.of());
    }

    // --- Envío -----------------------------------------------------------------------------------

    /**
     * Convoca: fija la lista de convocados, crea el evento en el calendario y pone en cola un correo por
     * dirección distinta. Sin nadie a quien convocar, {@code 422}; en el pasado, {@code 422}.
     */
    @Transactional
    public ResultadoEnvio convocar(UUID id) {
        Convocatoria c = bloqueada(id);
        if (c.getEstado() != EstadoConvocatoria.BORRADOR) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        if (!c.getPrimera().isAfter(Instant.now())) {
            throw ExcepcionNegocio.campoInvalido("fecha", "La reunión no puede ser en el pasado. Cambia la fecha.");
        }
        limitarEnvios(id);
        List<Convocado> lista = previstos(c);
        if (lista.isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("destino", "No hay ningún hermano activo a quien convocar.");
        }
        lista = convocados.saveAllAndFlush(lista);
        List<String> textos = textosPuntos(id);
        UUID evento = eventos.crearGestionado(OrigenEvento.CONVOCATORIA, c.getId(), datosEvento(c, textos));
        c.convocar(evento, quien());
        c = convocatorias.saveAndFlush(c);
        int correos = aviso.enviar(c, nombreTipo(c), textos, lista, AvisoConvocatoria.CONVOCATORIA);
        auditor.registrar("convocatoria.convocar", RECURSO, id, Map.of("convocados", lista.size(), "correos", correos));
        return new ResultadoEnvio(correos);
    }

    /** Envía la convocatoria solo a las direcciones de los convocados que aún no la han recibido. */
    @Transactional
    public ResultadoEnvio reenviar(UUID id) {
        Convocatoria c = bloqueada(id);
        if (c.getEstado() != EstadoConvocatoria.CONVOCADA) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        limitarEnvios(id);
        int correos = aviso.enviar(c, nombreTipo(c), textosPuntos(id), convocados.deLaConvocatoria(id),
                AvisoConvocatoria.CONVOCATORIA);
        auditor.registrar("convocatoria.reenviar", RECURSO, id, Map.of("correos", correos));
        return new ResultadoEnvio(correos);
    }

    /** Avisa a todos los convocados de que la convocatoria ha cambiado (fecha, hora, lugar u observaciones). */
    @Transactional
    public ResultadoEnvio avisarCambio(UUID id) {
        Convocatoria c = bloqueada(id);
        if (c.getEstado() != EstadoConvocatoria.CONVOCADA) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        limitarEnvios(id);
        int numero = c.siguienteAvisoCambio();
        c.tocar(quien());
        c = convocatorias.saveAndFlush(c);
        int correos = aviso.enviar(c, nombreTipo(c), textosPuntos(id), convocados.deLaConvocatoria(id),
                AvisoConvocatoria.cambio(numero));
        auditor.registrar("convocatoria.avisar_cambio", RECURSO, id, Map.of("aviso", numero, "correos", correos));
        return new ResultadoEnvio(correos);
    }

    /**
     * Añade hermanos activos a una convocatoria ya enviada (p. ej. un alta reciente). Los que ya estaban no se
     * repiten. Reciben el correo con «Reenviar».
     */
    @Transactional
    public ConvocatoriaDetalle anadirConvocados(UUID id, List<UUID> hermanos) {
        Convocatoria c = bloqueada(id);
        if (c.getEstado() != EstadoConvocatoria.CONVOCADA) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        Set<UUID> pedidos = new LinkedHashSet<>(hermanos);
        List<FichaContacto> fichas = censo.fichasActivas(pedidos);
        if (fichas.size() != pedidos.size()) {
            throw ExcepcionNegocio.campoInvalido("hermanos", "Algún hermano elegido no existe o está de baja.");
        }
        Set<UUID> yaEstan = convocados.deLaConvocatoria(id).stream().map(Convocado::getHermanoId)
                .collect(Collectors.toSet());
        List<Convocado> nuevos = fichas.stream().filter(f -> !yaEstan.contains(f.id()))
                .map(f -> new Convocado(id, f.id(), null, f.numero(), f.nombreCompleto())).toList();
        convocados.saveAllAndFlush(nuevos);
        c.tocar(quien());
        c = convocatorias.saveAndFlush(c);
        auditor.registrar("convocatoria.anadir_convocados", RECURSO, id, Map.of("anadidos", nuevos.size()));
        return detalle(c);
    }

    /**
     * Cancela un borrador o una convocatoria enviada. Su evento queda cancelado en el calendario; con
     * {@code avisar} (solo si ya se envió), un correo a cada convocado.
     */
    @Transactional
    public ResultadoEnvio cancelar(UUID id, boolean avisar) {
        Convocatoria c = bloqueada(id);
        EstadoConvocatoria antes = c.getEstado();
        if (antes != EstadoConvocatoria.BORRADOR && antes != EstadoConvocatoria.CONVOCADA) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        boolean conAviso = avisar && antes == EstadoConvocatoria.CONVOCADA;
        if (conAviso) {
            limitarEnvios(id);
        }
        c.cancelar(quien());
        c = convocatorias.saveAndFlush(c);
        if (c.getEventoId() != null) {
            eventos.cancelarGestionado(c.getEventoId(), OrigenEvento.CONVOCATORIA, c.getId(), true);
        }
        int correos = conAviso ? aviso.enviar(c, nombreTipo(c), textosPuntos(id), convocados.deLaConvocatoria(id),
                AvisoConvocatoria.CANCELACION) : 0;
        auditor.registrar("convocatoria.cancelar", RECURSO, id, Map.of("aviso", conAviso, "correos", correos));
        return new ResultadoEnvio(correos);
    }

    // --- Apoyo (también para asistencia y portal) ------------------------------------------------

    ConvocatoriaDetalle detalle(Convocatoria c) {
        ZonedDateTime primera = c.getPrimera().atZone(MADRID);
        Seleccion seleccion = seleccion(c.getId());
        Set<UUID> elegidos = Set.copyOf(seleccion.perfiles());
        List<PerfilResumen> perfilesElegidos = elegidos.isEmpty() ? List.of()
                : perfiles.perfiles().stream().filter(p -> elegidos.contains(p.id())).toList();
        return new ConvocatoriaDetalle(c.getId(), c.getTitulo(), tipos().get(c.getTipoActoId()), primera.toLocalDate(),
                primera.toLocalTime(), horaSegunda(c), c.getPrimera(), c.getSegunda(), c.getLugar(), c.getObservaciones(),
                textosPuntos(c.getId()), c.getDestino(), perfilesElegidos, censo.referencias(seleccion.hermanos()),
                c.getEstado(), c.getEventoId(), quorum(c), asistenciaAbierta(c), c.getAvisosCambio(),
                c.getConvocadaEn(), c.getCelebradaEn(), c.getCanceladaEn(), c.getCreado(), c.getActualizado(),
                c.getEstado() == EstadoConvocatoria.CELEBRADA
                        ? actas.findByConvocatoriaId(c.getId()).map(Acta::getId).orElse(null) : null);
    }

    /** Se registra asistencia desde el día de la reunión hasta que se cierra. */
    static boolean asistenciaAbierta(Convocatoria c) {
        return c.getEstado() == EstadoConvocatoria.CONVOCADA
                && !hoy().isBefore(c.getPrimera().atZone(MADRID).toLocalDate());
    }

    QuorumVista quorum(Convocatoria c) {
        List<Convocado> lista = c.getEstado() == EstadoConvocatoria.BORRADOR ? List.of()
                : convocados.deLaConvocatoria(c.getId());
        int presentes = (int) lista.stream().filter(v -> v.getAsistencia() == Asistencia.PRESENTE).count();
        int excusados = (int) lista.stream().filter(v -> v.getAsistencia() == Asistencia.EXCUSADO).count();
        return CalculoQuorum.calcular(lista.size(), presentes, excusados, c.getQuorumPrimera(), c.getQuorumSegunda(),
                c.getSegunda() != null);
    }

    List<String> textosPuntos(UUID convocatoriaId) {
        return puntos.findByConvocatoriaIdOrderByOrden(convocatoriaId).stream().map(ConvocatoriaPunto::getTexto)
                .toList();
    }

    Map<UUID, TipoActoResumen> tipos() {
        return eventos.tiposActo().stream()
                .collect(Collectors.toMap(TipoActoResumen::id, t -> t, (a, b) -> a, LinkedHashMap::new));
    }

    static LocalTime horaSegunda(Convocatoria c) {
        return c.getSegunda() == null ? null : c.getSegunda().atZone(MADRID).toLocalTime();
    }

    Convocatoria obligatoria(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return convocatorias.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    Convocatoria bloqueada(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return convocatorias.bloquear(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    static UUID quien() {
        return ContextoEntidad.usuario()
                .orElseThrow(() -> new IllegalStateException("Secretaría exige una persona en el contexto"));
    }

    private String nombreTipo(Convocatoria c) {
        TipoActoResumen tipo = tipos().get(c.getTipoActoId());
        return tipo == null ? "" : tipo.nombre();
    }

    /** Convocados y presentes por convocatoria. */
    private Map<UUID, int[]> contar(List<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, int[]> resultado = new HashMap<>();
        for (Object[] fila : convocados.contar(ids)) {
            resultado.put((UUID) fila[0], new int[] {((Number) fila[1]).intValue(), ((Number) fila[2]).intValue()});
        }
        return resultado;
    }

    /**
     * Quién quedaría convocado hoy (sin guardar): todos los hermanos activos o la selección, con los perfiles
     * resueltos ahora. Una persona con ficha activa se convoca por su ficha; sin ella, por su acceso.
     */
    private List<Convocado> previstos(Convocatoria c) {
        UUID id = c.getId();
        if (c.getDestino() == DestinoConvocatoria.TODOS) {
            return censo.fichasActivas().stream()
                    .map(f -> new Convocado(id, f.id(), null, f.numero(), f.nombreCompleto())).toList();
        }
        Seleccion seleccion = seleccion(id);
        List<PersonaConPerfil> personas = membresias.personasConPerfiles(seleccion.perfiles());
        Set<UUID> fichasPedidas = new LinkedHashSet<>(seleccion.hermanos());
        personas.stream().map(PersonaConPerfil::hermanoId).filter(h -> h != null).forEach(fichasPedidas::add);
        Map<UUID, FichaContacto> fichas = censo.fichasActivas(fichasPedidas).stream()
                .collect(Collectors.toMap(FichaContacto::id, f -> f, (a, b) -> a, LinkedHashMap::new));
        Map<UUID, UUID> usuarioDeFicha = new HashMap<>();
        List<PersonaConPerfil> sinFicha = new ArrayList<>();
        Set<UUID> usuariosVistos = new HashSet<>();
        for (PersonaConPerfil persona : personas) {
            if (persona.hermanoId() != null && fichas.containsKey(persona.hermanoId())) {
                usuarioDeFicha.putIfAbsent(persona.hermanoId(), persona.usuarioId());
            } else if (usuariosVistos.add(persona.usuarioId())) {
                sinFicha.add(persona);
            }
        }
        List<Convocado> resultado = new ArrayList<>();
        Set<UUID> elegidasDirectamente = Set.copyOf(seleccion.hermanos());
        for (FichaContacto f : fichas.values()) {
            if (elegidasDirectamente.contains(f.id()) || usuarioDeFicha.containsKey(f.id())) {
                resultado.add(new Convocado(id, f.id(), usuarioDeFicha.get(f.id()), f.numero(), f.nombreCompleto()));
            }
        }
        sinFicha.forEach(p -> resultado.add(new Convocado(id, null, p.usuarioId(), null, p.nombre())));
        return resultado;
    }

    private void limitarEnvios(UUID id) {
        long recientes = ACCIONES_DE_ENVIO.stream().mapToLong(a -> auditor.contarRecientes(a, Duration.ofMinutes(1)))
                .sum();
        if (recientes >= ENVIOS_POR_MINUTO) {
            auditor.registrarDenegado("convocatoria.enviar", RECURSO, id, Map.of("motivo", "limite_por_minuto"));
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
    }

    private DatosEvento datosEvento(Convocatoria c, List<String> textos) {
        ZonedDateTime primera = c.getPrimera().atZone(MADRID);
        StringBuilder descripcion = new StringBuilder();
        if (c.getSegunda() != null) {
            descripcion.append("Primera convocatoria: ").append(primera.toLocalTime()).append(". Segunda: ")
                    .append(horaSegunda(c)).append(".\n\n");
        }
        descripcion.append("Orden del día:\n");
        for (int i = 0; i < textos.size(); i++) {
            descripcion.append(i + 1).append(". ").append(textos.get(i)).append('\n');
        }
        String texto = descripcion.toString().strip();
        if (texto.length() > MAX_DESCRIPCION_EVENTO) {
            texto = texto.substring(0, MAX_DESCRIPCION_EVENTO - 1) + "…";
        }
        VisibilidadEvento visibilidad = c.getDestino() == DestinoConvocatoria.TODOS ? VisibilidadEvento.TODOS
                : VisibilidadEvento.SOLO_CARGOS;
        return new DatosEvento(c.getTitulo(), c.getTipoActoId(), primera.toLocalDate(), primera.toLocalTime(), null,
                null, false, c.getLugar(), texto, visibilidad);
    }

    private Seleccion seleccion(UUID convocatoriaId) {
        List<UUID> perfilesElegidos = new ArrayList<>();
        List<UUID> hermanosElegidos = new ArrayList<>();
        for (ConvocatoriaDestinatario d : destinatarios.findByConvocatoriaId(convocatoriaId)) {
            if (d.getPerfilId() != null) {
                perfilesElegidos.add(d.getPerfilId());
            } else {
                hermanosElegidos.add(d.getHermanoId());
            }
        }
        return new Seleccion(perfilesElegidos, hermanosElegidos);
    }

    private void guardarPuntos(UUID convocatoriaId, List<String> textos) {
        List<ConvocatoriaPunto> nuevos = new ArrayList<>();
        for (int i = 0; i < textos.size(); i++) {
            nuevos.add(new ConvocatoriaPunto(convocatoriaId, i + 1, textos.get(i)));
        }
        puntos.saveAllAndFlush(nuevos);
    }

    private void guardarSeleccion(UUID convocatoriaId, Limpios limpios) {
        List<ConvocatoriaDestinatario> nuevos = new ArrayList<>();
        limpios.perfiles().forEach(p -> nuevos.add(ConvocatoriaDestinatario.perfil(convocatoriaId, p)));
        limpios.hermanos().forEach(h -> nuevos.add(ConvocatoriaDestinatario.hermano(convocatoriaId, h)));
        destinatarios.saveAllAndFlush(nuevos);
    }

    /** Comprueba tipo de acto, horas, orden del día y selección (todo de la entidad activa). */
    private Limpios validar(DatosConvocatoria datos) {
        TipoActoResumen tipo = tipos().get(datos.tipoActoId());
        if (tipo == null) {
            throw ExcepcionNegocio.campoInvalido("tipoActoId", "El tipo de acto elegido no existe.");
        }
        String titulo = datos.titulo() == null || datos.titulo().isBlank() ? tipo.nombre() : datos.titulo().strip();
        if (titulo.length() > 150) {
            titulo = titulo.substring(0, 150);
        }
        Instant primera = ZonedDateTime.of(datos.fecha(), datos.horaPrimera(), MADRID).toInstant();
        Instant segunda = null;
        if (datos.horaSegunda() != null) {
            segunda = ZonedDateTime.of(datos.fecha(), datos.horaSegunda(), MADRID).toInstant();
            if (!segunda.isAfter(primera)) {
                throw ExcepcionNegocio.campoInvalido("horaSegunda",
                        "La segunda convocatoria tiene que ser más tarde que la primera, el mismo día.");
            }
        }
        List<String> textos = datos.puntos().stream().map(p -> p == null ? "" : p.strip()).filter(p -> !p.isEmpty())
                .toList();
        if (textos.isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("puntos", "Escribe al menos un punto del orden del día.");
        }
        if (textos.size() > MAX_PUNTOS) {
            throw ExcepcionNegocio.campoInvalido("puntos", "El orden del día puede tener como mucho 30 puntos.");
        }
        if (textos.stream().anyMatch(p -> p.length() > MAX_TEXTO_PUNTO)) {
            throw ExcepcionNegocio.campoInvalido("puntos", "Cada punto puede tener como mucho 500 caracteres.");
        }
        String lugar = limpio(datos.lugar());
        String observaciones = limpio(datos.observaciones());
        if (datos.destino() == DestinoConvocatoria.TODOS) {
            return new Limpios(titulo, primera, segunda, lugar, observaciones, textos, List.of(), List.of());
        }
        List<UUID> perfilesPedidos = List.copyOf(new LinkedHashSet<>(datos.perfilesONada()));
        List<UUID> hermanosPedidos = List.copyOf(new LinkedHashSet<>(datos.hermanosONada()));
        if (perfilesPedidos.isEmpty() && hermanosPedidos.isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("destino", "Elige al menos un perfil o un hermano.");
        }
        Set<UUID> perfilesDeLaEntidad = perfiles.perfiles().stream().map(PerfilResumen::id).collect(Collectors.toSet());
        if (!perfilesDeLaEntidad.containsAll(perfilesPedidos)) {
            throw ExcepcionNegocio.campoInvalido("perfiles", "Algún perfil elegido no existe.");
        }
        if (!censo.activos(hermanosPedidos).containsAll(hermanosPedidos)) {
            throw ExcepcionNegocio.campoInvalido("hermanos", "Algún hermano elegido no existe o está de baja.");
        }
        return new Limpios(titulo, primera, segunda, lugar, observaciones, textos, perfilesPedidos, hermanosPedidos);
    }

    private static String limpio(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }

    private record Limpios(String titulo, Instant primera, Instant segunda, String lugar, String observaciones,
            List<String> puntos, List<UUID> perfiles, List<UUID> hermanos) {
    }

    private record Seleccion(List<UUID> perfiles, List<UUID> hermanos) {
    }
}

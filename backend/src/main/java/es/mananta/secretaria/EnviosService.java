package es.mananta.secretaria;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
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

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.MembresiaService;
import es.mananta.acceso.PerfilService;
import es.mananta.acceso.api.PerfilResumen;
import es.mananta.acceso.api.PersonaConPerfil;
import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.api.FichaContacto;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.correo.CorreoNuevo;
import es.mananta.comun.correo.EstadoCorreo;
import es.mananta.comun.correo.ServicioCorreo;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.InterceptorPermisos;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.documentos.DocumentosService;
import es.mananta.documentos.api.VersionParaEnvio;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.EntidadResumen;
import es.mananta.secretaria.api.AlcanceEnvio;
import es.mananta.secretaria.api.DatosEnvio;
import es.mananta.secretaria.api.DestinatarioEnvioVista;
import es.mananta.secretaria.api.DestinatariosEnvio;
import es.mananta.secretaria.api.DestinoConvocatoria;
import es.mananta.secretaria.api.ElementoEnvioVista;
import es.mananta.secretaria.api.ElementoPedido;
import es.mananta.secretaria.api.EnvioDetalle;
import es.mananta.secretaria.api.EnvioResumen;
import es.mananta.secretaria.api.HermanoSinCorreo;
import es.mananta.secretaria.api.PaginaEnvios;
import es.mananta.secretaria.api.TipoElementoEnvio;

/**
 * Envíos de actas y documentos con enlace seguro (S26): crear (un enlace por hermano, un correo cada uno),
 * registro, revocar y reenviar. Del token solo se guarda el hash. Crear es idempotente por el id del envío.
 */
@Service
public class EnviosService {

    static final int TAMANO_PAGINA = 50;
    static final int ENVIOS_POR_MINUTO = 10;
    private static final String RECURSO = "envio";
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("d/M/yyyy");

    private final EnvioRepository envios;
    private final EnvioElementoRepository elementos;
    private final EnvioDestinatarioRepository destinatarios;
    private final ActasService actas;
    private final DocumentosService documentos;
    private final ContactosCensoService censo;
    private final MembresiaService membresias;
    private final PerfilService perfiles;
    private final EntidadService entidades;
    private final ServicioCorreo correo;
    private final Auditor auditor;
    private final String urlPublica;

    EnviosService(EnvioRepository envios, EnvioElementoRepository elementos,
            EnvioDestinatarioRepository destinatarios, ActasService actas, DocumentosService documentos,
            ContactosCensoService censo, MembresiaService membresias, PerfilService perfiles,
            EntidadService entidades, ServicioCorreo correo, Auditor auditor,
            @Value("${mananta.url-publica:}") String urlPublica) {
        this.envios = envios;
        this.elementos = elementos;
        this.destinatarios = destinatarios;
        this.actas = actas;
        this.documentos = documentos;
        this.censo = censo;
        this.membresias = membresias;
        this.perfiles = perfiles;
        this.entidades = entidades;
        this.correo = correo;
        this.auditor = auditor;
        this.urlPublica = urlPublica == null ? "" : urlPublica.strip().replaceAll("/+$", "");
    }

    // --- Consulta --------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public PaginaEnvios listar(int pagina) {
        ContextoEntidad.entidadActivaObligatoria();
        int desde = Math.max(0, pagina);
        Page<Envio> resultado = envios.findAll(PageRequest.of(desde, TAMANO_PAGINA, Sort.by(Sort.Order.desc("creado"))));
        List<UUID> ids = resultado.getContent().stream().map(Envio::getId).toList();
        Map<UUID, Integer> numElementos = new HashMap<>();
        if (!ids.isEmpty()) {
            elementos.findByEnvioIdInOrderByOrden(ids).forEach(e -> numElementos.merge(e.getEnvioId(), 1, Integer::sum));
        }
        Map<UUID, Integer> numDestinatarios = new HashMap<>();
        if (!ids.isEmpty()) {
            for (Object[] fila : destinatarios.contarPorEnvio(ids)) {
                numDestinatarios.put((UUID) fila[0], ((Number) fila[1]).intValue());
            }
        }
        List<EnvioResumen> lista = resultado.getContent().stream()
                .map(e -> new EnvioResumen(e.getId(), e.getCreado(), e.getAsunto(), numElementos.getOrDefault(e.getId(), 0),
                        numDestinatarios.getOrDefault(e.getId(), 0), e.getCaducaEl(), e.revocado()))
                .toList();
        return new PaginaEnvios(lista, desde, TAMANO_PAGINA, resultado.getTotalElements());
    }

    @Transactional(readOnly = true)
    public EnvioDetalle detalle(UUID id) {
        return detalle(obligatorio(id));
    }

    /** A cuántos hermanos llegaría una selección: activos, con correo y quiénes no lo tienen. */
    @Transactional(readOnly = true)
    public AlcanceEnvio alcance(DestinatariosEnvio destinatarios) {
        ContextoEntidad.entidadActivaObligatoria();
        List<FichaContacto> fichas = resolver(destinatarios);
        List<HermanoSinCorreo> sin = fichas.stream().filter(f -> direccion(f) == null)
                .map(f -> new HermanoSinCorreo(f.numero(), f.nombreCompleto())).toList();
        return new AlcanceEnvio(fichas.size(), fichas.size() - sin.size(), sin);
    }

    // --- Creación --------------------------------------------------------------------------------

    @Transactional
    public EnvioDetalle crear(DatosEnvio datos) {
        UUID entidadId = ContextoEntidad.entidadActivaObligatoria();
        if (urlPublica.isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.URL_PUBLICA_NO_CONFIGURADA);
        }
        var existente = envios.findById(datos.id());
        if (existente.isPresent()) {
            return detalle(existente.get());
        }
        if (auditor.contarRecientes("envio.crear", java.time.Duration.ofMinutes(1)) >= ENVIOS_POR_MINUTO) {
            auditor.registrarDenegado("envio.crear", RECURSO, datos.id(), Map.of("motivo", "limite_por_minuto"));
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        List<EnvioElemento> nuevos = elementosDe(datos);
        List<FichaContacto> fichas = resolver(datos.destinatarios()).stream().filter(f -> direccion(f) != null).toList();
        if (fichas.isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("destinatarios",
                    "Ningún hermano de la selección tiene correo en su ficha.");
        }
        String nombreEntidad = entidades.buscar(entidadId).map(EntidadResumen::nombre).orElse("");
        String asunto = datos.asunto() == null || datos.asunto().isBlank()
                ? correo.texto("envio.asunto_defecto", nombreEntidad) : datos.asunto().strip();
        String mensaje = datos.mensaje() == null || datos.mensaje().isBlank() ? null : datos.mensaje().strip();
        int dias = datos.dias();
        LocalDate caduca = ConvocatoriasService.hoy().plusDays(dias);

        Envio envio = envios.saveAndFlush(new Envio(datos.id(), asunto, mensaje, dias, caduca, ConvocatoriasService.quien()));
        elementos.saveAllAndFlush(nuevos.stream().map(e -> e.paraEnvio(envio.getId())).toList());
        for (FichaContacto ficha : fichas) {
            enviarEnlace(envio, nuevos, ficha, caduca);
        }
        auditor.registrar("envio.crear", RECURSO, envio.getId(),
                Map.of("elementos", nuevos.size(), "destinatarios", fichas.size(), "dias", dias));
        return detalle(envio);
    }

    // --- Revocar y reenviar ----------------------------------------------------------------------

    /** Revoca todos los enlaces del envío. */
    @Transactional
    public EnvioDetalle revocar(UUID id) {
        Envio envio = bloqueado(id);
        if (envio.revocado()) {
            throw new ExcepcionNegocio(CodigoError.REVOCADO);
        }
        envio.revocar(ConvocatoriasService.quien());
        destinatarios.findByEnvioIdOrderByNumeroAscCreadoAsc(id).forEach(EnvioDestinatario::revocar);
        envios.saveAndFlush(envio);
        auditor.registrar("envio.revocar", RECURSO, id, Map.of("alcance", "envio"));
        return detalle(envio);
    }

    /** Revoca el enlace de un destinatario. */
    @Transactional
    public EnvioDetalle revocarDestinatario(UUID id, UUID destinatarioId) {
        Envio envio = bloqueado(id);
        EnvioDestinatario d = destinatario(id, destinatarioId);
        if (d.revocado()) {
            throw new ExcepcionNegocio(CodigoError.REVOCADO);
        }
        d.revocar();
        destinatarios.saveAndFlush(d);
        auditor.registrar("envio.revocar", RECURSO, id, Map.of("alcance", "destinatario"));
        return detalle(envio);
    }

    /**
     * Revoca el enlace del destinatario y le manda uno nuevo. Si el envío ya caducó o está revocado, el nuevo
     * enlace vale los mismos días desde hoy (y el envío vuelve a estar vigente para esa persona).
     */
    @Transactional
    public EnvioDetalle reenviar(UUID id, UUID destinatarioId) {
        Envio envio = bloqueado(id);
        EnvioDestinatario anterior = destinatario(id, destinatarioId);
        if (anterior.getReemplazadoPor() != null) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        if (urlPublica.isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.URL_PUBLICA_NO_CONFIGURADA);
        }
        if (auditor.contarRecientes("envio.reenviar", java.time.Duration.ofMinutes(1)) >= ENVIOS_POR_MINUTO) {
            auditor.registrarDenegado("envio.reenviar", RECURSO, id, Map.of("motivo", "limite_por_minuto"));
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        FichaContacto ficha = censo.fichasActivas(List.of(anterior.getHermanoId())).stream().findFirst()
                .filter(f -> direccion(f) != null)
                .orElseThrow(() -> ExcepcionNegocio.campoInvalido("destinatario",
                        "El hermano ya no está activo o no tiene correo en su ficha."));
        LocalDate hoy = ConvocatoriasService.hoy();
        LocalDate caduca = envio.getCaducaEl().isBefore(hoy) ? hoy.plusDays(envio.getDiasValidez()) : envio.getCaducaEl();
        List<EnvioElemento> lista = elementos.findByEnvioIdOrderByOrden(id);
        EnvioDestinatario nuevo = enviarEnlace(envio, lista, ficha, caduca);
        anterior.reemplazar(nuevo.getId());
        destinatarios.saveAndFlush(anterior);
        auditor.registrar("envio.reenviar", RECURSO, id, Map.of());
        return detalle(envio);
    }

    // --- Apoyo -----------------------------------------------------------------------------------

    /** Crea el enlace de un hermano y deja su correo en la cola. */
    private EnvioDestinatario enviarEnlace(Envio envio, List<EnvioElemento> lista, FichaContacto ficha, LocalDate caduca) {
        String direccion = direccion(ficha);
        String token = TokenEnlace.nuevo();
        EnvioDestinatario d = destinatarios.saveAndFlush(new EnvioDestinatario(envio.getId(), ficha.id(), ficha.numero(),
                ficha.nombreCompleto(), AvisoConvocatoria.huella(direccion), TokenEnlace.hash(token), caduca));
        Map<String, Object> variables = new HashMap<>();
        variables.put("nombrePersona", ficha.nombre() == null ? "" : ficha.nombre());
        variables.put("mensaje", envio.getMensaje() == null ? "" : envio.getMensaje());
        variables.put("caduca", FECHA.format(caduca));
        variables.put("elementos", lista.stream().map(EnvioElemento::getTitulo).toList());
        variables.put("enlace", urlPublica + "/enlace#" + token);
        UUID correoId = correo.encolar(new CorreoNuevo(direccion, envio.getAsunto(), "envio", variables));
        d.anotarCorreo(correoId);
        return destinatarios.saveAndFlush(d);
    }

    private List<EnvioElemento> elementosDe(DatosEnvio datos) {
        boolean puedeVerDocumentos = InterceptorPermisos.cumple(ContextoEntidad.permisos(), Modulo.DOCUMENTOS,
                NivelPermiso.VER);
        Set<String> vistos = new HashSet<>();
        List<EnvioElemento> resultado = new ArrayList<>();
        int orden = 1;
        for (ElementoPedido pedido : datos.elementos()) {
            if (!vistos.add(pedido.tipo() + ":" + pedido.id())) {
                throw ExcepcionNegocio.campoInvalido("elementos", "Hay un elemento repetido.");
            }
            if (pedido.tipo() == TipoElementoEnvio.ACTA) {
                resultado.add(EnvioElemento.acta(null, orden++, pedido.id(), actas.tituloParaEnvio(pedido.id())));
            } else {
                if (!puedeVerDocumentos) {
                    throw new ExcepcionNegocio(CodigoError.SIN_PERMISO);
                }
                VersionParaEnvio v = documentos.vigenteParaEnvio(pedido.id());
                resultado.add(EnvioElemento.documento(null, orden++, v.documentoId(), v.versionId(), v.titulo()));
            }
        }
        return resultado;
    }

    /** Hermanos activos de la selección (todos, o perfiles y hermanos elegidos), sin repetir. */
    private List<FichaContacto> resolver(DestinatariosEnvio d) {
        if (d.destino() == DestinoConvocatoria.TODOS) {
            return censo.fichasActivas();
        }
        List<UUID> perfilesPedidos = List.copyOf(new LinkedHashSet<>(d.perfilesONada()));
        List<UUID> hermanosPedidos = List.copyOf(new LinkedHashSet<>(d.hermanosONada()));
        if (perfilesPedidos.isEmpty() && hermanosPedidos.isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("destinatarios", "Elige al menos un perfil o un hermano.");
        }
        Set<UUID> deLaEntidad = perfiles.perfiles().stream().map(PerfilResumen::id).collect(Collectors.toSet());
        if (!deLaEntidad.containsAll(perfilesPedidos)) {
            throw ExcepcionNegocio.campoInvalido("perfiles", "Algún perfil elegido no existe.");
        }
        if (!censo.activos(hermanosPedidos).containsAll(hermanosPedidos)) {
            throw ExcepcionNegocio.campoInvalido("hermanos", "Algún hermano elegido no existe o está de baja.");
        }
        Set<UUID> fichas = new LinkedHashSet<>(hermanosPedidos);
        for (PersonaConPerfil p : membresias.personasConPerfiles(perfilesPedidos)) {
            if (p.hermanoId() != null) {
                fichas.add(p.hermanoId());
            }
        }
        Map<UUID, FichaContacto> activas = censo.fichasActivas(fichas).stream()
                .collect(Collectors.toMap(FichaContacto::id, f -> f, (a, b) -> a, LinkedHashMap::new));
        return List.copyOf(activas.values());
    }

    /** Correo válido de la ficha, normalizado, o {@code null}. */
    static String direccion(FichaContacto ficha) {
        if (ficha.email() == null) {
            return null;
        }
        String limpio = ficha.email().strip().toLowerCase(java.util.Locale.ROOT);
        return ServicioCorreo.direccionValida(limpio) ? limpio : null;
    }

    private EnvioDetalle detalle(Envio envio) {
        List<EnvioElemento> lista = elementos.findByEnvioIdOrderByOrden(envio.getId());
        List<EnvioDestinatario> todos = destinatarios.findByEnvioIdOrderByNumeroAscCreadoAsc(envio.getId());
        Map<UUID, EstadoCorreo> estados = correo.estados(todos.stream().map(EnvioDestinatario::getCorreoId)
                .filter(java.util.Objects::nonNull).toList());
        List<ElementoEnvioVista> vistaElementos = lista.stream()
                .map(e -> new ElementoEnvioVista(e.getOrden(), e.getTipo(),
                        e.getTipo() == TipoElementoEnvio.ACTA ? e.getActaId() : e.getDocumentoId(), e.getTitulo(),
                        e.getTipo() == TipoElementoEnvio.ACTA || e.getDocumentoVersionId() != null))
                .toList();
        List<DestinatarioEnvioVista> vistaDestinatarios = todos.stream().filter(d -> d.getReemplazadoPor() == null)
                .map(d -> new DestinatarioEnvioVista(d.getId(), d.getNumero(), d.getNombre(),
                        d.getCorreoId() == null || !estados.containsKey(d.getCorreoId()) ? null
                                : estados.get(d.getCorreoId()).name(),
                        d.getCaducaEl(), d.getRevocadoEn(), d.getPrimerAcceso(), d.getUltimoAcceso(), d.getConsultas(),
                        d.getDescargas()))
                .toList();
        return new EnvioDetalle(envio.getId(), envio.getCreado(), envio.getAsunto(), envio.getMensaje(),
                envio.getDiasValidez(), envio.getCaducaEl(), envio.getRevocadoEn(), vistaElementos, vistaDestinatarios);
    }

    private Envio obligatorio(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return envios.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private Envio bloqueado(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return envios.bloquear(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private EnvioDestinatario destinatario(UUID envioId, UUID destinatarioId) {
        return destinatarios.findByIdAndEnvioId(destinatarioId, envioId)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }
}

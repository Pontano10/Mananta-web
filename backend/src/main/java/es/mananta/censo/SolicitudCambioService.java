package es.mananta.censo;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.UsuarioService;
import es.mananta.acceso.api.ContactoUsuario;
import es.mananta.censo.api.CampoSolicitud;
import es.mananta.censo.api.DatosSolicitudCambio;
import es.mananta.censo.api.EstadoSolicitud;
import es.mananta.censo.api.HermanoReferencia;
import es.mananta.censo.api.PaginaSolicitudes;
import es.mananta.censo.api.SolicitudDetalle;
import es.mananta.censo.api.SolicitudPortal;
import es.mananta.censo.api.SolicitudResumen;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.correo.CorreoNuevo;
import es.mananta.comun.correo.ServicioCorreo;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;

/**
 * Solicitudes de cambio de datos (S20). El hermano solo propone cambios sobre su propia ficha (la de su
 * sesión); Secretaría, con {@code CENSO:EDITAR}, los aplica o los rechaza. Como mucho una pendiente por
 * hermano (lo garantiza un índice único parcial). Resolver bloquea la fila, así que dos resoluciones a la
 * vez van una detrás de otra: la segunda responde {@code 409 solicitud_resuelta} y solo sale un correo.
 */
@Service
public class SolicitudCambioService {

    static final int TAMANO_PAGINA = 50;
    private static final String RECURSO = "solicitud_cambio";

    private final SolicitudCambioRepository solicitudes;
    private final FichaDeLaSesion sesion;
    private final HermanoRepository hermanos;
    private final HermanoService fichas;
    private final UsuarioService usuarios;
    private final ServicioCorreo correo;
    private final Auditor auditor;

    SolicitudCambioService(SolicitudCambioRepository solicitudes, FichaDeLaSesion sesion, HermanoRepository hermanos,
            HermanoService fichas, UsuarioService usuarios, ServicioCorreo correo, Auditor auditor) {
        this.solicitudes = solicitudes;
        this.sesion = sesion;
        this.hermanos = hermanos;
        this.fichas = fichas;
        this.usuarios = usuarios;
        this.correo = correo;
        this.auditor = auditor;
    }

    // --- Portal ----------------------------------------------------------------------------------

    /** Mi última solicitud, o {@code null}. */
    @Transactional(readOnly = true)
    public SolicitudPortal mia() {
        return ultimaDe(sesion.obligatoria().getId());
    }

    @Transactional(readOnly = true)
    SolicitudPortal ultimaDe(UUID hermanoId) {
        return solicitudes.findFirstByHermanoIdOrderByCreadaEnDesc(hermanoId).map(SolicitudCambioService::portal)
                .orElse(null);
    }

    /**
     * Pide un cambio sobre mi ficha. Solo se guardan los campos que cambian de verdad; sin ninguno y sin
     * comentario, {@code 422}. Con otra pendiente, {@code 409 solicitud_pendiente}.
     */
    @Transactional
    public SolicitudPortal crear(DatosSolicitudCambio datos) {
        Hermano yo = sesion.obligatoria();
        Map<CampoSolicitud, String> actuales = fichas.valoresActuales(yo.getId());
        Map<CampoSolicitud, String> propuestos = new EnumMap<>(CampoSolicitud.class);
        proponer(propuestos, actuales, CampoSolicitud.EMAIL, datos.email() == null ? null
                : datos.email().strip().toLowerCase(Locale.ROOT));
        proponer(propuestos, actuales, CampoSolicitud.TELEFONO, datos.telefono());
        proponer(propuestos, actuales, CampoSolicitud.DIRECCION, datos.direccion());
        proponer(propuestos, actuales, CampoSolicitud.CODIGO_POSTAL, datos.codigoPostal());
        proponer(propuestos, actuales, CampoSolicitud.LOCALIDAD, datos.localidad());
        proponer(propuestos, actuales, CampoSolicitud.PROVINCIA, datos.provincia());
        String comentario = limpiar(datos.comentario());
        if (propuestos.isEmpty() && comentario == null) {
            throw ExcepcionNegocio.campoInvalido("comentario",
                    "No has cambiado ningún dato. Cambia alguno o explica en el comentario qué hay que corregir.");
        }
        if (solicitudes.existsByHermanoIdAndEstado(yo.getId(), EstadoSolicitud.PENDIENTE)) {
            throw new ExcepcionNegocio(CodigoError.SOLICITUD_PENDIENTE);
        }
        SolicitudCambioDatos nueva = new SolicitudCambioDatos(yo.getId(), quien(), propuestos, comentario);
        try {
            nueva = solicitudes.saveAndFlush(nueva);
        } catch (DataIntegrityViolationException e) {
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains("uq_solicitud_cambio_pendiente")) {
                throw new ExcepcionNegocio(CodigoError.SOLICITUD_PENDIENTE);
            }
            throw e;
        }
        auditor.registrar("solicitud.crear", RECURSO, nueva.getId(), Map.of("hermano", yo.getId(),
                "campos", String.join(",", nueva.nombresDeCampos()), "comentario", comentario != null));
        return portal(nueva);
    }

    /** Anula mi solicitud pendiente. Una ajena responde {@code 404}, igual que una inexistente. */
    @Transactional
    public void anular(UUID id) {
        Hermano yo = sesion.obligatoria();
        SolicitudCambioDatos solicitud = solicitudes.bloquear(id)
                .filter(s -> s.getHermanoId().equals(yo.getId()))
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        pendiente(solicitud);
        solicitud.resolver(EstadoSolicitud.ANULADA, quien(), null);
        auditor.registrar("solicitud.anular", RECURSO, id, Map.of("hermano", yo.getId()));
    }

    // --- Gestión ---------------------------------------------------------------------------------

    /** Solicitudes de la entidad activa de un estado (o todas), de 50 en 50. */
    @Transactional(readOnly = true)
    public PaginaSolicitudes listar(EstadoSolicitud estado, int pagina) {
        ContextoEntidad.entidadActivaObligatoria();
        int desde = Math.max(pagina, 0);
        // Las pendientes, de la más antigua a la más reciente (orden de llegada); el resto, al revés.
        Page<SolicitudCambioDatos> resultado = estado == null
                ? solicitudes.findAll(PageRequest.of(desde, TAMANO_PAGINA, Sort.by(Sort.Direction.DESC, "creadaEn")))
                : solicitudes.findByEstado(estado, PageRequest.of(desde, TAMANO_PAGINA, estado == EstadoSolicitud.PENDIENTE
                        ? Sort.by("creadaEn") : Sort.by(Sort.Direction.DESC, "creadaEn")));
        List<SolicitudResumen> elementos = resultado.getContent().stream()
                .map(s -> new SolicitudResumen(s.getId(), referencia(s.getHermanoId()), s.getEstado(),
                        s.nombresDeCampos(), s.getComentario() != null, s.getCreadaEn(), s.getResueltaEn()))
                .toList();
        return new PaginaSolicitudes(elementos, desde, TAMANO_PAGINA, resultado.getTotalElements());
    }

    /** Cuántas hay pendientes en la entidad activa (aviso en la pantalla Censo). */
    @Transactional(readOnly = true)
    public long pendientes() {
        ContextoEntidad.entidadActivaObligatoria();
        return solicitudes.countByEstado(EstadoSolicitud.PENDIENTE);
    }

    /** Detalle con «actual → propuesto» de cada campo (el actual solo mientras está pendiente). */
    @Transactional(readOnly = true)
    public SolicitudDetalle detalle(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return detalle(solicitudes.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO)));
    }

    /** Vuelca los campos propuestos a la ficha y avisa al hermano. */
    @Transactional
    public SolicitudDetalle aplicar(UUID id) {
        SolicitudCambioDatos solicitud = bloqueada(id);
        List<String> cambiados = fichas.aplicarSolicitud(solicitud.getHermanoId(), solicitud.propuestos(), id);
        solicitud.resolver(EstadoSolicitud.APLICADA, quien(), null);
        auditor.registrar("solicitud.aplicar", RECURSO, id, Map.of("hermano", solicitud.getHermanoId(),
                "campos", String.join(",", cambiados)));
        avisar(solicitud, "solicitud.aplicada.asunto", "solicitud-aplicada", null);
        return detalle(solicitud);
    }

    /** Rechaza la solicitud con un motivo (que se envía al hermano) y le avisa. */
    @Transactional
    public SolicitudDetalle rechazar(UUID id, String motivo) {
        String limpio = limpiar(motivo);
        if (limpio == null) {
            throw ExcepcionNegocio.campoInvalido("motivo", "Indica el motivo del rechazo: se lo enviaremos al hermano.");
        }
        SolicitudCambioDatos solicitud = bloqueada(id);
        solicitud.resolver(EstadoSolicitud.RECHAZADA, quien(), limpio);
        auditor.registrar("solicitud.rechazar", RECURSO, id, Map.of("hermano", solicitud.getHermanoId()));
        avisar(solicitud, "solicitud.rechazada.asunto", "solicitud-rechazada", limpio);
        return detalle(solicitud);
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private SolicitudCambioDatos bloqueada(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        SolicitudCambioDatos solicitud = solicitudes.bloquear(id)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        pendiente(solicitud);
        return solicitud;
    }

    private static void pendiente(SolicitudCambioDatos solicitud) {
        if (solicitud.getEstado() != EstadoSolicitud.PENDIENTE) {
            throw new ExcepcionNegocio(CodigoError.SOLICITUD_RESUELTA);
        }
    }

    /** Aviso por correo (outbox) a quien la pidió, si sigue existiendo como usuario. */
    private void avisar(SolicitudCambioDatos solicitud, String asunto, String plantilla, String motivo) {
        ContactoUsuario usuario = usuarios.contacto(solicitud.getSolicitadoPor()).orElse(null);
        if (usuario == null || usuario.email() == null) {
            return;
        }
        Map<String, Object> variables = new HashMap<>();
        variables.put("nombrePersona", usuario.nombre() == null ? "" : usuario.nombre());
        variables.put("motivo", motivo == null ? "" : motivo);
        correo.encolar(new CorreoNuevo(usuario.email(), correo.texto(asunto), plantilla, variables));
    }

    private SolicitudDetalle detalle(SolicitudCambioDatos s) {
        boolean pendiente = s.getEstado() == EstadoSolicitud.PENDIENTE;
        Map<CampoSolicitud, String> actuales = pendiente ? fichas.valoresActuales(s.getHermanoId()) : Map.of();
        List<SolicitudDetalle.Cambio> cambios = new ArrayList<>();
        s.propuestos().forEach((campo, valor) ->
                cambios.add(new SolicitudDetalle.Cambio(campo.nombre(), pendiente ? actuales.get(campo) : null, valor)));
        return new SolicitudDetalle(s.getId(), referencia(s.getHermanoId()), s.getEstado(), cambios, s.getComentario(),
                s.getCreadaEn(), s.getResueltaEn(), s.getMotivoRechazo());
    }

    private HermanoReferencia referencia(UUID hermanoId) {
        return hermanos.findById(hermanoId).map(HermanoService::referencia).orElse(null);
    }

    private static SolicitudPortal portal(SolicitudCambioDatos s) {
        return new SolicitudPortal(s.getId(), s.getEstado(), s.nombresDeCampos(), s.getComentario(), s.getCreadaEn(),
                s.getResueltaEn(), s.getMotivoRechazo());
    }

    /** Añade el campo si viene en la petición y cambia el valor actual (vacío = quitar el dato). */
    private static void proponer(Map<CampoSolicitud, String> propuestos, Map<CampoSolicitud, String> actuales,
            CampoSolicitud campo, String valor) {
        if (valor == null) {
            return;
        }
        String limpio = limpiar(valor);
        if (!Objects.equals(limpio, actuales.get(campo))) {
            propuestos.put(campo, limpio);
        }
    }

    private static String limpiar(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }

    private static UUID quien() {
        return ContextoEntidad.usuario()
                .orElseThrow(() -> new IllegalStateException("Las solicitudes exigen una persona en el contexto"));
    }
}

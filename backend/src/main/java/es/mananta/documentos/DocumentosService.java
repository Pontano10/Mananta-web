package es.mananta.documentos;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import es.mananta.acceso.MembresiaService;
import es.mananta.acceso.PerfilService;
import es.mananta.acceso.UsuarioService;
import es.mananta.acceso.api.ContactoUsuario;
import es.mananta.acceso.api.PerfilResumen;
import es.mananta.acceso.api.PersonaConPerfil;
import es.mananta.acceso.api.TipoPerfil;
import es.mananta.censo.ContactosCensoService;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.ContenidoFichero;
import es.mananta.comun.ficheros.FicheroInfo;
import es.mananta.comun.ficheros.PoliticaFicheros;
import es.mananta.comun.ficheros.ServicioFicheros;
import es.mananta.comun.ficheros.TipoFichero;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.documentos.api.AlcanceDocumento;
import es.mananta.documentos.api.AlcancePedido;
import es.mananta.documentos.api.DatosDocumento;
import es.mananta.documentos.api.DocumentoDetalle;
import es.mananta.documentos.api.DocumentoResumen;
import es.mananta.documentos.api.PaginaDocumentos;
import es.mananta.documentos.api.VersionParaEnvio;
import es.mananta.documentos.api.VersionVista;
import es.mananta.documentos.api.VisibilidadDocumento;

/**
 * Gestión de la biblioteca de documentos (S23): subir, cambiar, publicar en el portal (visibilidad distinta
 * de {@code INTERNO}), versiones y borrado. Cada descarga comprueba permisos, queda auditada y está limitada
 * a 60 por minuto y persona (contadas en la auditoría, sin estado en memoria).
 */
@Service
public class DocumentosService {

    static final int TAMANO_PAGINA = 50;
    static final int MAX_VERSIONES = 20;
    static final int MAX_NOTA = 200;
    static final int DESCARGAS_POR_MINUTO = 60;
    static final String DESCARGAR = "documento.descargar";
    static final PoliticaFicheros POLITICA = new PoliticaFicheros("documentos", DataSize.ofMegabytes(20),
            Set.of(TipoFichero.PDF, TipoFichero.DOCX, TipoFichero.XLSX, TipoFichero.PNG, TipoFichero.JPEG,
                    TipoFichero.WEBP));
    private static final String RECURSO = "documento";
    private static final String HERMANO = "HERMANO";

    private final DocumentoRepository documentos;
    private final DocumentoVersionRepository versiones;
    private final DocumentoDestinatarioRepository destinatarios;
    private final CarpetasService carpetas;
    private final PerfilService perfiles;
    private final MembresiaService membresias;
    private final UsuarioService usuarios;
    private final ContactosCensoService censo;
    private final ServicioFicheros ficheros;
    private final Auditor auditor;

    DocumentosService(DocumentoRepository documentos, DocumentoVersionRepository versiones,
            DocumentoDestinatarioRepository destinatarios, CarpetasService carpetas, PerfilService perfiles,
            MembresiaService membresias, UsuarioService usuarios, ContactosCensoService censo,
            ServicioFicheros ficheros, Auditor auditor) {
        this.documentos = documentos;
        this.versiones = versiones;
        this.destinatarios = destinatarios;
        this.carpetas = carpetas;
        this.perfiles = perfiles;
        this.membresias = membresias;
        this.usuarios = usuarios;
        this.censo = censo;
        this.ficheros = ficheros;
        this.auditor = auditor;
    }

    // --- Consulta --------------------------------------------------------------------------------

    /**
     * Documentos de una carpeta (sin carpeta, los de la raíz) por título, de 50 en 50. Con texto de búsqueda,
     * en toda la biblioteca.
     */
    @Transactional(readOnly = true)
    public PaginaDocumentos listar(UUID carpeta, String buscar, int pagina) {
        ContextoEntidad.entidadActivaObligatoria();
        int desde = Math.max(pagina, 0);
        Pageable orden = PageRequest.of(desde, TAMANO_PAGINA, Sort.by(Sort.Order.asc("titulo"), Sort.Order.asc("id")));
        String texto = buscar == null ? "" : buscar.strip();
        Page<Documento> resultado;
        if (!texto.isEmpty()) {
            resultado = documentos.buscar(patron(texto), orden);
        } else if (carpeta != null) {
            resultado = documentos.findByCarpetaId(carpeta, orden);
        } else {
            resultado = documentos.findByCarpetaIdIsNull(orden);
        }
        Map<UUID, FicheroDeVersion> vigentes = vigentes(resultado.getContent());
        List<DocumentoResumen> elementos = resultado.getContent().stream().map(d -> {
            FicheroDeVersion v = vigentes.get(d.getId());
            return new DocumentoResumen(d.getId(), d.getTitulo(), d.getCarpetaId(), d.getVisibilidad(),
                    v == null ? 0 : v.version().getNumero(), v == null ? null : v.info().nombre(),
                    v == null ? null : v.info().tipoMime(), v == null ? 0 : v.info().tamano(), d.getActualizado());
        }).toList();
        return new PaginaDocumentos(elementos, desde, TAMANO_PAGINA, resultado.getTotalElements());
    }

    @Transactional(readOnly = true)
    public DocumentoDetalle detalle(UUID id) {
        return detalle(obligatorio(id));
    }

    /**
     * Personas que verían en el portal un documento con esa visibilidad y esa selección, para la
     * confirmación de publicar antes de guardar. Valida la selección igual que al guardar.
     */
    @Transactional(readOnly = true)
    public AlcanceDocumento alcance(AlcancePedido pedido) {
        ContextoEntidad.entidadActivaObligatoria();
        Datos limpios = validar(new DatosDocumento("alcance", null, null, pedido.visibilidad(), pedido.perfiles(),
                pedido.hermanos()));
        return new AlcanceDocumento(switch (pedido.visibilidad()) {
            case INTERNO -> 0;
            case TODOS -> censo.contarActivos();
            case SOLO_CARGOS -> personasDistintas(membresias.personasConPerfiles(perfilesDeCargo()), Set.of());
            case SELECCION -> personasDistintas(membresias.personasConPerfiles(limpios.perfiles()),
                    censo.activos(limpios.hermanos()));
        });
    }

    // --- Escritura -------------------------------------------------------------------------------

    /** Sube un documento nuevo con su primera versión. */
    @Transactional
    public DocumentoDetalle crear(DatosDocumento datos, MultipartFile fichero, String nota) {
        ContextoEntidad.entidadActivaObligatoria();
        Datos limpios = validar(datos);
        String notaLimpia = nota(nota);
        Documento documento = new Documento(quien());
        documento.cambiar(limpios.titulo(), limpios.descripcion(), datos.carpetaId(), datos.visibilidad(), quien());
        documento = documentos.saveAndFlush(documento);
        guardarSeleccion(documento.getId(), limpios);
        FicheroInfo info = guardarFichero(fichero);
        versiones.saveAndFlush(new DocumentoVersion(documento.getId(), 1, info.id(), notaLimpia, quien()));
        auditor.registrar("documento.crear", RECURSO, documento.getId(), Map.of("visibilidad", datos.visibilidad()));
        return detalle(documento);
    }

    /** Cambia datos, carpeta y visibilidad. Sacarlo de {@code INTERNO} lo publica; volver lo retira. */
    @Transactional
    public DocumentoDetalle actualizar(UUID id, DatosDocumento datos) {
        Documento documento = bloqueado(id);
        Datos limpios = validar(datos);
        VisibilidadDocumento antes = documento.getVisibilidad();
        documento.cambiar(limpios.titulo(), limpios.descripcion(), datos.carpetaId(), datos.visibilidad(), quien());
        documento = documentos.saveAndFlush(documento);
        destinatarios.deleteAllInBatch(destinatarios.findByDocumentoId(id));
        guardarSeleccion(id, limpios);
        auditor.registrar("documento.editar", RECURSO, id, Map.of("visibilidad", datos.visibilidad()));
        if (!antes.enPortal() && datos.visibilidad().enPortal()) {
            auditor.registrar("documento.publicar", RECURSO, id, Map.of("visibilidad", datos.visibilidad()));
        } else if (antes.enPortal() && !datos.visibilidad().enPortal()) {
            auditor.registrar("documento.retirar", RECURSO, id, Map.of());
        }
        return detalle(documento);
    }

    /** Sube una versión nueva, que pasa a ser la vigente. Como mucho 20: {@code 409 max_versiones}. */
    @Transactional
    public DocumentoDetalle subirVersion(UUID id, MultipartFile fichero, String nota) {
        Documento documento = bloqueado(id);
        String notaLimpia = nota(nota);
        List<DocumentoVersion> actuales = versiones.findByDocumentoIdOrderByNumeroDesc(id);
        if (actuales.size() >= MAX_VERSIONES) {
            throw new ExcepcionNegocio(CodigoError.MAX_VERSIONES);
        }
        int numero = actuales.isEmpty() ? 1 : actuales.get(0).getNumero() + 1;
        FicheroInfo info = guardarFichero(fichero);
        versiones.saveAndFlush(new DocumentoVersion(id, numero, info.id(), notaLimpia, quien()));
        documento.nuevaVersion(quien());
        documento = documentos.saveAndFlush(documento);
        auditor.registrar("documento.version_subir", RECURSO, id, Map.of("version", numero));
        return detalle(documento);
    }

    /** Borra una versión antigua y su fichero. La vigente o la única: {@code 409 version_vigente}. */
    @Transactional
    public DocumentoDetalle borrarVersion(UUID id, UUID versionId) {
        Documento documento = bloqueado(id);
        List<DocumentoVersion> actuales = versiones.findByDocumentoIdOrderByNumeroDesc(id);
        DocumentoVersion version = actuales.stream().filter(v -> v.getId().equals(versionId)).findFirst()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        if (actuales.get(0).getId().equals(versionId)) {
            throw new ExcepcionNegocio(CodigoError.VERSION_VIGENTE);
        }
        versiones.delete(version);
        versiones.flush();
        ficheros.borrar(POLITICA, version.getFicheroId());
        documento.tocar(quien());
        documento = documentos.saveAndFlush(documento);
        auditor.registrar("documento.version_borrar", RECURSO, id, Map.of("version", version.getNumero()));
        return detalle(documento);
    }

    /** Borra el documento con todas sus versiones; los ficheros salen del almacén al confirmar. */
    @Transactional
    public void borrar(UUID id) {
        Documento documento = bloqueado(id);
        List<DocumentoVersion> todas = versiones.findByDocumentoIdOrderByNumeroDesc(id);
        versiones.deleteAllInBatch(todas);
        destinatarios.deleteAllInBatch(destinatarios.findByDocumentoId(id));
        documentos.delete(documento);
        documentos.flush();
        todas.forEach(v -> ficheros.borrar(POLITICA, v.getFicheroId()));
        auditor.registrar("documento.borrar", RECURSO, id, Map.of("versiones", todas.size()));
    }

    // --- Descarga --------------------------------------------------------------------------------

    /** Descarga de cualquier versión desde Gestión. La versión debe ser de ese documento. */
    @Transactional
    public ContenidoFichero descargar(UUID id, UUID versionId) {
        Documento documento = obligatorio(id);
        DocumentoVersion version = versiones.findByIdAndDocumentoId(versionId, documento.getId())
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        return abrir(documento, version, "GESTION");
    }

    /**
     * Comprueba el límite por minuto, deja constancia de la descarga y abre el fichero. Las descargas
     * denegadas por el límite también quedan en la auditoría.
     */
    ContenidoFichero abrir(Documento documento, DocumentoVersion version, String origen) {
        if (auditor.contarRecientes(DESCARGAR, Duration.ofMinutes(1)) >= DESCARGAS_POR_MINUTO) {
            auditor.registrarDenegado(DESCARGAR, RECURSO, documento.getId(), Map.of("motivo", "limite_por_minuto"));
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        auditor.registrar(DESCARGAR, RECURSO, documento.getId(), Map.of("version", version.getNumero(), "origen", origen));
        return ficheros.abrir(POLITICA, version.getFicheroId());
    }

    // --- Envíos con enlace seguro (S26) ------------------------------------------------------------

    /** Versión vigente de un documento de la entidad activa, para fijarla en un envío; {@code 404} si no existe. */
    @Transactional(readOnly = true)
    public VersionParaEnvio vigenteParaEnvio(UUID documentoId) {
        Documento documento = obligatorio(documentoId);
        DocumentoVersion vigente = versiones.findByDocumentoIdOrderByNumeroDesc(documentoId).stream().findFirst()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        return new VersionParaEnvio(documento.getId(), vigente.getId(), vigente.getNumero(), documento.getTitulo());
    }

    /**
     * Abre una versión concreta para un enlace de envío (S26), sin sesión; vacío si el documento o la versión
     * ya no existen. Queda en la auditoría como cualquier descarga, con origen {@code ENLACE}.
     */
    @Transactional
    public java.util.Optional<ContenidoFichero> abrirParaEnlace(UUID documentoId, UUID versionId) {
        return documentos.findById(documentoId)
                .flatMap(d -> versiones.findByIdAndDocumentoId(versionId, d.getId()))
                .map(v -> {
                    auditor.registrar(DESCARGAR, RECURSO, documentoId, Map.of("version", v.getNumero(), "origen", "ENLACE"));
                    return ficheros.abrir(POLITICA, v.getFicheroId());
                });
    }

    // --- Apoyo (también para el portal) ----------------------------------------------------------

    /** Versión vigente de cada documento con los datos de su fichero. */
    Map<UUID, FicheroDeVersion> vigentes(List<Documento> lista) {
        if (lista.isEmpty()) {
            return Map.of();
        }
        Map<UUID, FicheroDeVersion> resultado = new java.util.HashMap<>();
        for (DocumentoVersion v : versiones.vigentes(lista.stream().map(Documento::getId).toList())) {
            ficheros.buscar(POLITICA, v.getFicheroId()).ifPresent(info -> resultado.put(v.getDocumentoId(),
                    new FicheroDeVersion(v, info)));
        }
        return resultado;
    }

    DocumentoVersion vigente(UUID documentoId) {
        return versiones.findByDocumentoIdOrderByNumeroDesc(documentoId).stream().findFirst()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    /** Perfiles de la entidad que cuentan como cargo: todos menos Hermano. */
    Set<UUID> perfilesDeCargo() {
        return perfiles.perfiles().stream().filter(DocumentosService::esCargo).map(PerfilResumen::id)
                .collect(Collectors.toSet());
    }

    static boolean esCargo(PerfilResumen p) {
        return !(p.tipo() == TipoPerfil.BASE && HERMANO.equals(p.codigo()));
    }

    static String patron(String texto) {
        String limpio = texto.toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return "%" + limpio + "%";
    }

    record FicheroDeVersion(DocumentoVersion version, FicheroInfo info) {
    }

    // --- Privado ---------------------------------------------------------------------------------

    private DocumentoDetalle detalle(Documento d) {
        Seleccion seleccion = seleccion(d.getId());
        Set<UUID> elegidos = Set.copyOf(seleccion.perfiles());
        List<PerfilResumen> perfilesElegidos = perfiles.perfiles().stream().filter(p -> elegidos.contains(p.id()))
                .toList();
        List<DocumentoVersion> todas = versiones.findByDocumentoIdOrderByNumeroDesc(d.getId());
        Map<UUID, String> autores = new java.util.HashMap<>();
        List<VersionVista> vistas = new ArrayList<>();
        for (int i = 0; i < todas.size(); i++) {
            DocumentoVersion v = todas.get(i);
            String autor = autores.computeIfAbsent(v.getSubidoPor(),
                    u -> usuarios.contacto(u).map(ContactoUsuario::nombre).orElse(""));
            boolean vigente = i == 0;
            ficheros.buscar(POLITICA, v.getFicheroId()).ifPresent(info -> vistas.add(new VersionVista(v.getId(),
                    v.getNumero(), info.nombre(), info.tipoMime(), info.tamano(), v.getNota(), autor, v.getSubido(),
                    vigente)));
        }
        return new DocumentoDetalle(d.getId(), d.getTitulo(), d.getDescripcion(), d.getCarpetaId(),
                carpetas.ruta(d.getCarpetaId()), d.getVisibilidad(), perfilesElegidos,
                censo.referencias(seleccion.hermanos()), vistas, d.getPublicadoEn(), d.getCreado(), d.getActualizado());
    }

    private Seleccion seleccion(UUID documentoId) {
        List<UUID> perfilesElegidos = new ArrayList<>();
        List<UUID> hermanosElegidos = new ArrayList<>();
        for (DocumentoDestinatario d : destinatarios.findByDocumentoId(documentoId)) {
            if (d.getPerfilId() != null) {
                perfilesElegidos.add(d.getPerfilId());
            } else {
                hermanosElegidos.add(d.getHermanoId());
            }
        }
        return new Seleccion(perfilesElegidos, hermanosElegidos);
    }

    private void guardarSeleccion(UUID documentoId, Datos limpios) {
        List<DocumentoDestinatario> nuevos = new ArrayList<>();
        limpios.perfiles().forEach(p -> nuevos.add(DocumentoDestinatario.perfil(documentoId, p)));
        limpios.hermanos().forEach(h -> nuevos.add(DocumentoDestinatario.hermano(documentoId, h)));
        destinatarios.saveAllAndFlush(nuevos);
    }

    /** Carpeta, perfiles y hermanos de la entidad activa; con {@code SELECCION}, al menos uno. */
    private Datos validar(DatosDocumento datos) {
        String titulo = datos.titulo().strip();
        String descripcion = datos.descripcion() == null || datos.descripcion().isBlank() ? null
                : datos.descripcion().strip();
        carpetas.comprobarExiste(datos.carpetaId(), "carpetaId");
        if (datos.visibilidad() != VisibilidadDocumento.SELECCION) {
            return new Datos(titulo, descripcion, List.of(), List.of());
        }
        List<UUID> perfilesPedidos = List.copyOf(new LinkedHashSet<>(datos.perfilesONada()));
        List<UUID> hermanosPedidos = List.copyOf(new LinkedHashSet<>(datos.hermanosONada()));
        if (perfilesPedidos.isEmpty() && hermanosPedidos.isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("visibilidad", "Elige al menos un perfil o un hermano.");
        }
        Set<UUID> perfilesDeLaEntidad = perfiles.perfiles().stream().map(PerfilResumen::id).collect(Collectors.toSet());
        if (!perfilesDeLaEntidad.containsAll(perfilesPedidos)) {
            throw ExcepcionNegocio.campoInvalido("perfiles", "Algún perfil elegido no existe.");
        }
        if (!censo.activos(hermanosPedidos).containsAll(hermanosPedidos)) {
            throw ExcepcionNegocio.campoInvalido("hermanos", "Algún hermano elegido no existe o está de baja.");
        }
        return new Datos(titulo, descripcion, perfilesPedidos, hermanosPedidos);
    }

    private static String nota(String nota) {
        if (nota == null || nota.isBlank()) {
            return null;
        }
        String limpia = nota.strip();
        if (limpia.length() > MAX_NOTA) {
            throw ExcepcionNegocio.campoInvalido("nota", "La nota no puede pasar de 200 caracteres.");
        }
        return limpia;
    }

    private FicheroInfo guardarFichero(MultipartFile fichero) {
        if (fichero == null || fichero.isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("fichero", "Elige el fichero del documento.");
        }
        try (InputStream contenido = fichero.getInputStream()) {
            return ficheros.guardar(POLITICA, fichero.getOriginalFilename(), contenido);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer el documento subido", e);
        }
    }

    private static long personasDistintas(List<PersonaConPerfil> personas, Set<UUID> fichas) {
        Set<Object> distintas = new HashSet<>(fichas);
        for (PersonaConPerfil persona : personas) {
            distintas.add(persona.hermanoId() != null ? persona.hermanoId() : persona.usuarioId());
        }
        return distintas.size();
    }

    Documento obligatorio(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return documentos.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private Documento bloqueado(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return documentos.bloquear(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static UUID quien() {
        return ContextoEntidad.usuario()
                .orElseThrow(() -> new IllegalStateException("Los documentos exigen una persona en el contexto"));
    }

    private record Datos(String titulo, String descripcion, List<UUID> perfiles, List<UUID> hermanos) {
    }

    private record Seleccion(List<UUID> perfiles, List<UUID> hermanos) {
    }
}

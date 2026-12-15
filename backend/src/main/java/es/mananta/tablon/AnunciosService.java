package es.mananta.tablon;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

import es.mananta.acceso.PerfilService;
import es.mananta.acceso.api.PerfilResumen;
import es.mananta.censo.ContactosCensoService;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.ContenidoFichero;
import es.mananta.comun.ficheros.FicheroInfo;
import es.mananta.comun.ficheros.PoliticaFicheros;
import es.mananta.comun.ficheros.ServicioFicheros;
import es.mananta.comun.ficheros.TipoFichero;
import es.mananta.comun.html.SaneadorHtml;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.tablon.api.AdjuntoVista;
import es.mananta.tablon.api.AlcanceAnuncio;
import es.mananta.tablon.api.AnuncioDetalle;
import es.mananta.tablon.api.AnuncioResumen;
import es.mananta.tablon.api.DatosAnuncio;
import es.mananta.tablon.api.DestinoAnuncio;
import es.mananta.tablon.api.EstadoAnuncio;
import es.mananta.tablon.api.FiltroAnuncios;
import es.mananta.tablon.api.PaginaAnuncios;

/**
 * Gestión del tablón (S21): redactar, publicar, retirar y borrar anuncios, con sus destinatarios y adjuntos.
 * Publicar y retirar bloquean el anuncio, así que dos publicaciones a la vez van una detrás de otra: la
 * segunda responde {@code 409 estado_no_valido} y el aviso por correo sale una sola vez.
 */
@Service
public class AnunciosService {

    static final int TAMANO_PAGINA = 50;
    static final int MAX_ADJUNTOS = 5;
    static final int MAX_CUERPO = 20_000;
    static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    static final PoliticaFicheros POLITICA = new PoliticaFicheros("tablon", DataSize.ofMegabytes(10),
            Set.of(TipoFichero.PDF, TipoFichero.PNG, TipoFichero.JPEG, TipoFichero.WEBP, TipoFichero.DOCX,
                    TipoFichero.XLSX));
    private static final String RECURSO = "anuncio";

    private final AnuncioRepository anuncios;
    private final AnuncioDestinatarioRepository destinatarios;
    private final AnuncioAdjuntoRepository adjuntos;
    private final PerfilService perfiles;
    private final ContactosCensoService censo;
    private final ServicioFicheros ficheros;
    private final AvisoAnuncio aviso;
    private final Auditor auditor;

    AnunciosService(AnuncioRepository anuncios, AnuncioDestinatarioRepository destinatarios,
            AnuncioAdjuntoRepository adjuntos, PerfilService perfiles, ContactosCensoService censo,
            ServicioFicheros ficheros, AvisoAnuncio aviso, Auditor auditor) {
        this.anuncios = anuncios;
        this.destinatarios = destinatarios;
        this.adjuntos = adjuntos;
        this.perfiles = perfiles;
        this.censo = censo;
        this.ficheros = ficheros;
        this.aviso = aviso;
        this.auditor = auditor;
    }

    static LocalDate hoy() {
        return LocalDate.now(MADRID);
    }

    // --- Consulta --------------------------------------------------------------------------------

    /** Anuncios de la entidad activa, de 50 en 50: borradores por última edición, el resto por publicación. */
    @Transactional(readOnly = true)
    public PaginaAnuncios listar(FiltroAnuncios filtro, int pagina) {
        ContextoEntidad.entidadActivaObligatoria();
        int desde = Math.max(pagina, 0);
        Pageable porPublicacion = PageRequest.of(desde, TAMANO_PAGINA,
                Sort.by(Sort.Order.desc("publicadoEn"), Sort.Order.desc("actualizado")));
        Pageable porEdicion = PageRequest.of(desde, TAMANO_PAGINA, Sort.by(Sort.Direction.DESC, "actualizado"));
        Page<Anuncio> resultado = filtro == null ? anuncios.findAll(porEdicion) : switch (filtro) {
            case BORRADORES -> anuncios.findByEstado(EstadoAnuncio.BORRADOR, porEdicion);
            case VIGENTES -> anuncios.vigentes(hoy(), porPublicacion);
            case CADUCADOS -> anuncios.caducados(hoy(), porPublicacion);
            case RETIRADOS -> anuncios.findByEstado(EstadoAnuncio.RETIRADO, porPublicacion);
        };
        Map<UUID, Long> numAdjuntos = contarAdjuntos(resultado.getContent());
        LocalDate hoy = hoy();
        List<AnuncioResumen> elementos = resultado.getContent().stream()
                .map(a -> new AnuncioResumen(a.getId(), a.getTitulo(), a.getEstado(), caducado(a, hoy), a.getDestino(),
                        a.getCaducaEl(), a.getPublicadoEn(), a.getAvisoEnviadoEn() != null,
                        numAdjuntos.getOrDefault(a.getId(), 0L).intValue(), a.getActualizado()))
                .toList();
        return new PaginaAnuncios(elementos, desde, TAMANO_PAGINA, resultado.getTotalElements());
    }

    @Transactional(readOnly = true)
    public AnuncioDetalle detalle(UUID id) {
        return detalle(obligatorio(id));
    }

    /** Personas que lo verían y correos que saldrían si se publica con aviso. */
    @Transactional(readOnly = true)
    public AlcanceAnuncio alcance(UUID id) {
        Anuncio anuncio = obligatorio(id);
        Seleccion seleccion = seleccion(anuncio.getId());
        return aviso.alcance(anuncio.getDestino(), seleccion.perfiles(), seleccion.hermanos());
    }

    // --- Redacción -------------------------------------------------------------------------------

    @Transactional
    public AnuncioDetalle crear(DatosAnuncio datos) {
        ContextoEntidad.entidadActivaObligatoria();
        Anuncio anuncio = new Anuncio(quien());
        Datos limpios = validar(datos, null);
        anuncio.cambiar(limpios.titulo(), limpios.cuerpo(), datos.destino(), datos.caducaEl(), quien());
        anuncio = anuncios.saveAndFlush(anuncio);
        guardarSeleccion(anuncio.getId(), limpios);
        auditor.registrar("anuncio.crear", RECURSO, anuncio.getId(), Map.of("destino", datos.destino()));
        return detalle(anuncio);
    }

    /** Cambia el anuncio en cualquier estado. Corregir uno publicado no reenvía el aviso. */
    @Transactional
    public AnuncioDetalle actualizar(UUID id, DatosAnuncio datos) {
        Anuncio anuncio = bloqueado(id);
        Datos limpios = validar(datos, anuncio.getCaducaEl());
        anuncio.cambiar(limpios.titulo(), limpios.cuerpo(), datos.destino(), datos.caducaEl(), quien());
        anuncio = anuncios.saveAndFlush(anuncio);
        destinatarios.deleteAllInBatch(destinatarios.findByAnuncioId(id));
        guardarSeleccion(id, limpios);
        auditor.registrar("anuncio.editar", RECURSO, id, Map.of("estado", anuncio.getEstado(),
                "destino", datos.destino()));
        return detalle(anuncio);
    }

    /** Borra un borrador con sus adjuntos. Uno publicado o retirado no se borra: {@code 409 anuncio_publicado}. */
    @Transactional
    public void borrar(UUID id) {
        Anuncio anuncio = bloqueado(id);
        if (anuncio.getEstado() != EstadoAnuncio.BORRADOR) {
            throw new ExcepcionNegocio(CodigoError.ANUNCIO_PUBLICADO);
        }
        List<UUID> ficherosDelAnuncio = adjuntos.findByAnuncioIdOrderByOrden(id).stream()
                .map(AnuncioAdjunto::getFicheroId).toList();
        adjuntos.deleteAllInBatch(adjuntos.findByAnuncioIdOrderByOrden(id));
        destinatarios.deleteAllInBatch(destinatarios.findByAnuncioId(id));
        anuncios.delete(anuncio);
        anuncios.flush();
        ficherosDelAnuncio.forEach(fichero -> ficheros.borrar(POLITICA, fichero));
        auditor.registrar("anuncio.borrar", RECURSO, id, Map.of("adjuntos", ficherosDelAnuncio.size()));
    }

    // --- Publicación -----------------------------------------------------------------------------

    /**
     * Publica un borrador o vuelve a publicar uno retirado. Con {@code avisar}, encola el aviso por correo
     * si nunca se envió. Ya publicado: {@code 409 estado_no_valido}; caducado: {@code 422 caducado}.
     */
    @Transactional
    public AnuncioDetalle publicar(UUID id, boolean avisar) {
        Anuncio anuncio = bloqueado(id);
        if (anuncio.getEstado() == EstadoAnuncio.PUBLICADO) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        if (anuncio.caducado(hoy())) {
            throw new ExcepcionNegocio(CodigoError.ANUNCIO_CADUCADO);
        }
        Seleccion seleccion = seleccion(id);
        if (anuncio.getDestino() == DestinoAnuncio.SELECCION && seleccion.vacia()) {
            throw ExcepcionNegocio.campoInvalido("destino", "Elige al menos un destinatario.");
        }
        anuncio.publicar(quien());
        int correos = 0;
        if (avisar && anuncio.getAvisoEnviadoEn() == null) {
            correos = aviso.avisar(anuncio, seleccion.perfiles(), seleccion.hermanos());
            anuncio.marcarAvisoEnviado();
        }
        anuncio = anuncios.saveAndFlush(anuncio);
        AlcanceAnuncio alcance = aviso.alcance(anuncio.getDestino(), seleccion.perfiles(), seleccion.hermanos());
        auditor.registrar("anuncio.publicar", RECURSO, id, Map.of("destino", anuncio.getDestino(),
                "personas", alcance.personas(), "aviso", avisar, "correos", correos));
        return detalle(anuncio);
    }

    /** Retira un anuncio publicado: deja de verse en el portal. Si no está publicado, {@code 409}. */
    @Transactional
    public AnuncioDetalle retirar(UUID id) {
        Anuncio anuncio = bloqueado(id);
        if (anuncio.getEstado() != EstadoAnuncio.PUBLICADO) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        anuncio.retirar(quien());
        anuncio = anuncios.saveAndFlush(anuncio);
        auditor.registrar("anuncio.retirar", RECURSO, id, Map.of());
        return detalle(anuncio);
    }

    // --- Adjuntos --------------------------------------------------------------------------------

    @Transactional
    public AnuncioDetalle subirAdjunto(UUID id, MultipartFile fichero) {
        Anuncio anuncio = bloqueado(id);
        long actuales = adjuntos.countByAnuncioId(id);
        if (actuales >= MAX_ADJUNTOS) {
            throw new ExcepcionNegocio(CodigoError.MAX_ADJUNTOS);
        }
        FicheroInfo info;
        try (InputStream contenido = fichero.getInputStream()) {
            info = ficheros.guardar(POLITICA, fichero.getOriginalFilename(), contenido);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer el adjunto subido", e);
        }
        int orden = adjuntos.findByAnuncioIdOrderByOrden(id).stream().mapToInt(AnuncioAdjunto::getOrden).max()
                .orElse(0) + 1;
        adjuntos.saveAndFlush(new AnuncioAdjunto(id, info.id(), orden));
        anuncio.tocar(quien());
        anuncio = anuncios.saveAndFlush(anuncio);
        auditor.registrar("anuncio.adjuntar", RECURSO, id, Map.of("fichero", info.id()));
        return detalle(anuncio);
    }

    @Transactional
    public AnuncioDetalle quitarAdjunto(UUID id, UUID ficheroId) {
        Anuncio anuncio = bloqueado(id);
        AnuncioAdjunto adjunto = adjuntos.findByAnuncioIdAndFicheroId(id, ficheroId)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        adjuntos.delete(adjunto);
        adjuntos.flush();
        ficheros.borrar(POLITICA, ficheroId);
        anuncio.tocar(quien());
        anuncio = anuncios.saveAndFlush(anuncio);
        auditor.registrar("anuncio.quitar_adjunto", RECURSO, id, Map.of("fichero", ficheroId));
        return detalle(anuncio);
    }

    /** Descarga de un adjunto desde Gestión. */
    @Transactional
    public ContenidoFichero adjunto(UUID id, UUID ficheroId) {
        obligatorio(id);
        adjuntos.findByAnuncioIdAndFicheroId(id, ficheroId)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        return ficheros.abrir(POLITICA, ficheroId);
    }

    // --- Apoyo -----------------------------------------------------------------------------------

    /** Adjuntos de un anuncio, en orden (también para el portal). */
    List<AdjuntoVista> adjuntosDe(UUID anuncioId) {
        List<AdjuntoVista> vistas = new ArrayList<>();
        for (AnuncioAdjunto adjunto : adjuntos.findByAnuncioIdOrderByOrden(anuncioId)) {
            ficheros.buscar(POLITICA, adjunto.getFicheroId()).ifPresent(info ->
                    vistas.add(new AdjuntoVista(info.id(), info.nombre(), info.tipoMime(), info.tamano())));
        }
        return vistas;
    }

    Map<UUID, Long> contarAdjuntos(List<Anuncio> lista) {
        if (lista.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Long> resultado = new HashMap<>();
        for (Object[] fila : adjuntos.contar(lista.stream().map(Anuncio::getId).toList())) {
            resultado.put((UUID) fila[0], (Long) fila[1]);
        }
        return resultado;
    }

    static boolean caducado(Anuncio anuncio, LocalDate hoy) {
        return anuncio.getEstado() == EstadoAnuncio.PUBLICADO && anuncio.caducado(hoy);
    }

    private AnuncioDetalle detalle(Anuncio a) {
        Seleccion seleccion = seleccion(a.getId());
        Set<UUID> elegidos = Set.copyOf(seleccion.perfiles());
        List<PerfilResumen> perfilesElegidos = perfiles.perfiles().stream().filter(p -> elegidos.contains(p.id()))
                .toList();
        return new AnuncioDetalle(a.getId(), a.getTitulo(), a.getCuerpoHtml(), a.getEstado(), caducado(a, hoy()),
                a.getDestino(), a.getCaducaEl(), perfilesElegidos, censo.referencias(seleccion.hermanos()),
                adjuntosDe(a.getId()), a.getPublicadoEn(), a.getAvisoEnviadoEn(), a.getCreado(), a.getActualizado());
    }

    private Seleccion seleccion(UUID anuncioId) {
        List<UUID> perfilesElegidos = new ArrayList<>();
        List<UUID> hermanosElegidos = new ArrayList<>();
        for (AnuncioDestinatario d : destinatarios.findByAnuncioId(anuncioId)) {
            if (d.getPerfilId() != null) {
                perfilesElegidos.add(d.getPerfilId());
            } else {
                hermanosElegidos.add(d.getHermanoId());
            }
        }
        return new Seleccion(perfilesElegidos, hermanosElegidos);
    }

    private void guardarSeleccion(UUID anuncioId, Datos limpios) {
        List<AnuncioDestinatario> nuevos = new ArrayList<>();
        limpios.perfiles().forEach(p -> nuevos.add(AnuncioDestinatario.perfil(anuncioId, p)));
        limpios.hermanos().forEach(h -> nuevos.add(AnuncioDestinatario.hermano(anuncioId, h)));
        destinatarios.saveAllAndFlush(nuevos);
    }

    /**
     * Sanea el cuerpo y comprueba la selección: perfiles de la entidad activa y hermanos activos de ella.
     * Una caducidad pasada solo se admite si ya era la del anuncio (corregir uno caducado).
     */
    private Datos validar(DatosAnuncio datos, LocalDate caducidadAnterior) {
        String titulo = datos.titulo().strip();
        String cuerpo = SaneadorHtml.sanear(datos.cuerpoHtml());
        if (cuerpo.isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("cuerpoHtml", "Escribe el texto del anuncio.");
        }
        if (cuerpo.length() > MAX_CUERPO) {
            throw ExcepcionNegocio.campoInvalido("cuerpoHtml", "El texto es demasiado largo. Acórtalo o ponlo como adjunto.");
        }
        if (datos.caducaEl() != null && datos.caducaEl().isBefore(hoy())
                && !Objects.equals(datos.caducaEl(), caducidadAnterior)) {
            throw ExcepcionNegocio.campoInvalido("caducaEl", "La fecha de caducidad no puede ser anterior a hoy.");
        }
        if (datos.destino() == DestinoAnuncio.TODOS) {
            return new Datos(titulo, cuerpo, List.of(), List.of());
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
        return new Datos(titulo, cuerpo, perfilesPedidos, hermanosPedidos);
    }

    private Anuncio obligatorio(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return anuncios.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private Anuncio bloqueado(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return anuncios.bloquear(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static UUID quien() {
        return ContextoEntidad.usuario()
                .orElseThrow(() -> new IllegalStateException("El tablón exige una persona en el contexto"));
    }

    private record Datos(String titulo, String cuerpo, List<UUID> perfiles, List<UUID> hermanos) {
    }

    private record Seleccion(List<UUID> perfiles, List<UUID> hermanos) {
        boolean vacia() {
            return perfiles.isEmpty() && hermanos.isEmpty();
        }
    }
}

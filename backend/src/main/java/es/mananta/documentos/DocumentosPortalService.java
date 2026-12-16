package es.mananta.documentos;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.MembresiaService;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.ContenidoFichero;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.documentos.DocumentosService.FicheroDeVersion;
import es.mananta.documentos.api.CarpetaPortal;
import es.mananta.documentos.api.DocumentoPortal;
import es.mananta.documentos.api.PaginaDocumentosPortal;

/**
 * Documentos en el portal del hermano (S23). Ve los publicados para todos, los «solo cargos» si tiene algún
 * perfil distinto de Hermano y los de una selección en la que está su ficha o alguno de sus perfiles; solo
 * la versión vigente. Todo sale de su membresía en la entidad activa, nunca del navegador. Lo que no le
 * corresponde responde el mismo {@code 404} que lo que no existe. Cada descarga queda auditada.
 */
@Service
public class DocumentosPortalService {

    static final int TAMANO_PAGINA = 50;
    static final int RECIENTES = 3;
    static final Duration VENTANA_RECIENTES = Duration.ofDays(30);
    /** Valor que no coincide con ningún id, para «sin ficha» y «sin perfiles» en la consulta. */
    private static final UUID NINGUNO = new UUID(0L, 0L);

    private final DocumentoRepository documentos;
    private final DocumentosService gestion;
    private final CarpetasService carpetas;
    private final MembresiaService membresias;

    DocumentosPortalService(DocumentoRepository documentos, DocumentosService gestion, CarpetasService carpetas,
            MembresiaService membresias) {
        this.documentos = documentos;
        this.gestion = gestion;
        this.carpetas = carpetas;
        this.membresias = membresias;
    }

    /** Carpetas que contienen, en ellas o debajo, algún documento que puedo ver (con sus antecesoras). */
    @Transactional(readOnly = true)
    public List<CarpetaPortal> carpetas() {
        ContextoEntidad.entidadActivaObligatoria();
        Yo yo = yo();
        Map<UUID, Carpeta> todas = carpetas.todas();
        Set<UUID> conAlgo = new LinkedHashSet<>();
        for (UUID id : documentos.carpetasConVisibles(yo.conCargo(), yo.ficha(), yo.perfiles())) {
            for (UUID actual = id; actual != null && todas.containsKey(actual) && conAlgo.add(actual);
                    actual = todas.get(actual).getPadreId()) {
                // Sube hasta la raíz añadiendo cada antecesora una sola vez.
            }
        }
        return todas.values().stream().filter(c -> conAlgo.contains(c.getId()))
                .map(c -> new CarpetaPortal(c.getId(), c.getNombre(), c.getPadreId())).toList();
    }

    /** Mis documentos de una carpeta (o de la raíz) por título; con búsqueda, en todas las carpetas. */
    @Transactional(readOnly = true)
    public PaginaDocumentosPortal listar(UUID carpeta, String buscar, int pagina) {
        ContextoEntidad.entidadActivaObligatoria();
        Yo yo = yo();
        int desde = Math.max(pagina, 0);
        Pageable orden = PageRequest.of(desde, TAMANO_PAGINA, Sort.by(Sort.Order.asc("titulo"), Sort.Order.asc("id")));
        String texto = buscar == null ? "" : buscar.strip();
        Page<Documento> resultado;
        if (!texto.isEmpty()) {
            resultado = documentos.visiblesBuscando(DocumentosService.patron(texto), yo.conCargo(), yo.ficha(),
                    yo.perfiles(), orden);
        } else if (carpeta != null) {
            resultado = documentos.visiblesEnCarpeta(carpeta, yo.conCargo(), yo.ficha(), yo.perfiles(), orden);
        } else {
            resultado = documentos.visiblesEnRaiz(yo.conCargo(), yo.ficha(), yo.perfiles(), orden);
        }
        return new PaginaDocumentosPortal(vistas(resultado.getContent()), desde, TAMANO_PAGINA,
                resultado.getTotalElements());
    }

    /** Los 3 documentos publicados o con versión nueva más recientes de los últimos 30 días. */
    @Transactional(readOnly = true)
    public List<DocumentoPortal> recientes() {
        ContextoEntidad.entidadActivaObligatoria();
        Yo yo = yo();
        return vistas(documentos.recientes(Instant.now().minus(VENTANA_RECIENTES), yo.conCargo(), yo.ficha(),
                yo.perfiles(), PageRequest.of(0, RECIENTES)));
    }

    /** Descarga la versión vigente de un documento que puedo ver; si no, {@code 404}. Queda auditada. */
    @Transactional
    public ContenidoFichero descargar(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        Yo yo = yo();
        Documento documento = documentos.visible(id, yo.conCargo(), yo.ficha(), yo.perfiles())
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        return gestion.abrir(documento, gestion.vigente(documento.getId()), "PORTAL");
    }

    private List<DocumentoPortal> vistas(List<Documento> lista) {
        Map<UUID, FicheroDeVersion> vigentes = gestion.vigentes(lista);
        return lista.stream().filter(d -> vigentes.containsKey(d.getId())).map(d -> {
            FicheroDeVersion v = vigentes.get(d.getId());
            return new DocumentoPortal(d.getId(), d.getTitulo(), d.getDescripcion(), d.getCarpetaId(),
                    v.info().nombre(), v.info().tipoMime(), v.info().tamano(), v.version().getNumero(),
                    d.getNovedadEn());
        }).toList();
    }

    /** Ficha, perfiles y si tengo cargo, siempre de la sesión. */
    private Yo yo() {
        Set<UUID> mios = new HashSet<>(membresias.perfilesDeLaSesion());
        boolean conCargo = !mios.isEmpty() && gestion.perfilesDeCargo().stream().anyMatch(mios::contains);
        if (mios.isEmpty()) {
            mios.add(NINGUNO);
        }
        return new Yo(membresias.hermanoDeLaSesion().orElse(NINGUNO), mios, conCargo);
    }

    private record Yo(UUID ficha, Set<UUID> perfiles, boolean conCargo) {
    }
}

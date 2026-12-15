package es.mananta.tablon;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.MembresiaService;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.ContenidoFichero;
import es.mananta.comun.ficheros.ServicioFicheros;
import es.mananta.comun.html.SaneadorHtml;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.tablon.api.AnuncioPortal;
import es.mananta.tablon.api.AnuncioPortalResumen;
import es.mananta.tablon.api.PaginaAnunciosPortal;

/**
 * Tablón en el portal del hermano (S21). Ve los anuncios publicados y vigentes dirigidos a todos, a su
 * ficha o a alguno de sus perfiles. Ficha y perfiles salen de su membresía en la entidad activa, nunca del
 * navegador. Lo que no le corresponde responde el mismo {@code 404} que lo que no existe.
 */
@Service
public class TablonPortalService {

    static final int TAMANO_PAGINA = 20;
    static final int MAX_EXTRACTO = 280;
    /** Valor que no coincide con ningún id, para «sin ficha» y «sin perfiles» en la consulta. */
    private static final UUID NINGUNO = new UUID(0L, 0L);

    private final AnuncioRepository anuncios;
    private final AnunciosService gestion;
    private final MembresiaService membresias;
    private final ServicioFicheros ficheros;

    TablonPortalService(AnuncioRepository anuncios, AnunciosService gestion, MembresiaService membresias,
            ServicioFicheros ficheros) {
        this.anuncios = anuncios;
        this.gestion = gestion;
        this.membresias = membresias;
        this.ficheros = ficheros;
    }

    /** Mis anuncios vigentes, del más reciente al más antiguo, de 20 en 20. */
    @Transactional(readOnly = true)
    public PaginaAnunciosPortal listar(int pagina) {
        ContextoEntidad.entidadActivaObligatoria();
        int desde = Math.max(pagina, 0);
        Page<Anuncio> resultado = anuncios.visiblesPara(AnunciosService.hoy(), miFicha(), misPerfiles(),
                PageRequest.of(desde, TAMANO_PAGINA, Sort.by(Sort.Order.desc("publicadoEn"), Sort.Order.desc("id"))));
        Map<UUID, Long> adjuntos = gestion.contarAdjuntos(resultado.getContent());
        List<AnuncioPortalResumen> elementos = resultado.getContent().stream()
                .map(a -> new AnuncioPortalResumen(a.getId(), a.getTitulo(),
                        SaneadorHtml.extracto(a.getCuerpoHtml(), MAX_EXTRACTO), a.getPublicadoEn(), a.getCaducaEl(),
                        adjuntos.getOrDefault(a.getId(), 0L).intValue()))
                .toList();
        return new PaginaAnunciosPortal(elementos, desde, TAMANO_PAGINA, resultado.getTotalElements());
    }

    @Transactional(readOnly = true)
    public AnuncioPortal detalle(UUID id) {
        Anuncio a = visible(id);
        return new AnuncioPortal(a.getId(), a.getTitulo(), a.getCuerpoHtml(), a.getPublicadoEn(), a.getCaducaEl(),
                gestion.adjuntosDe(a.getId()));
    }

    /** Adjunto de un anuncio que puedo ver; si no, {@code 404}. */
    @Transactional
    public ContenidoFichero adjunto(UUID id, UUID ficheroId) {
        Anuncio a = visible(id);
        boolean esSuyo = gestion.adjuntosDe(a.getId()).stream().anyMatch(adj -> adj.id().equals(ficheroId));
        if (!esSuyo) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        return ficheros.abrir(AnunciosService.POLITICA, ficheroId);
    }

    private Anuncio visible(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        LocalDate hoy = AnunciosService.hoy();
        return anuncios.visiblePara(id, hoy, miFicha(), misPerfiles())
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private UUID miFicha() {
        return membresias.hermanoDeLaSesion().orElse(NINGUNO);
    }

    private Set<UUID> misPerfiles() {
        Set<UUID> perfiles = new HashSet<>(membresias.perfilesDeLaSesion());
        if (perfiles.isEmpty()) {
            perfiles.add(NINGUNO);
        }
        return perfiles;
    }
}

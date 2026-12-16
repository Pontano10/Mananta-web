package es.mananta.censo;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.api.EstadoMandato;
import es.mananta.censo.api.FiltroCenso;
import es.mananta.censo.api.FiltroEstado;
import es.mananta.censo.api.HermanoCuota;
import es.mananta.censo.api.HermanoListado;
import es.mananta.censo.api.OrdenCenso;
import es.mananta.censo.api.PaginaHermanos;
import es.mananta.comun.multientidad.ContextoEntidad;

/**
 * Lo que Tesorería (S27) lee del censo: categoría, pagador y alta de cada ficha, sin datos sensibles.
 * Todo de la entidad activa (filtro común).
 */
@Service
public class CuotasCensoService {

    private static final int MAX_PAGINAS_BUSQUEDA = 100;

    private final HermanoRepository hermanos;
    private final MandatoSepaRepository mandatos;
    private final HermanoService fichas;

    CuotasCensoService(HermanoRepository hermanos, MandatoSepaRepository mandatos, HermanoService fichas) {
        this.hermanos = hermanos;
        this.mandatos = mandatos;
        this.fichas = fichas;
    }

    /** Todas las fichas de la entidad activa, por número. */
    @Transactional(readOnly = true)
    public List<HermanoCuota> hermanosParaCuota() {
        ContextoEntidad.entidadActivaObligatoria();
        Set<UUID> conMandato = new HashSet<>(mandatos.hermanosConMandato(EstadoMandato.VIGENTE));
        return hermanos.findAll().stream()
                .sorted((a, b) -> Integer.compare(a.getNumero(), b.getNumero()))
                .map(h -> {
                    UUID quienPaga = h.getPagadorId() == null ? h.getId() : h.getPagadorId();
                    return new HermanoCuota(h.getId(), h.getNumero(), h.getNombre(), h.getApellido1(),
                            h.getApellido2(), h.getEstado(), h.getFechaAlta(), h.getCategoriaCuotaId(),
                            h.getPagadorId(), conMandato.contains(quienPaga));
                }).toList();
    }

    /** Una ficha de la entidad activa; vacío si no existe o es de otra entidad. */
    @Transactional(readOnly = true)
    public Optional<HermanoCuota> hermanoParaCuota(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return hermanos.findById(id).map(h -> {
            UUID quienPaga = h.getPagadorId() == null ? h.getId() : h.getPagadorId();
            boolean mandato = mandatos.findByHermanoIdAndEstado(quienPaga, EstadoMandato.VIGENTE).isPresent();
            return new HermanoCuota(h.getId(), h.getNumero(), h.getNombre(), h.getApellido1(), h.getApellido2(),
                    h.getEstado(), h.getFechaAlta(), h.getCategoriaCuotaId(), h.getPagadorId(), mandato);
        });
    }

    /** Ids de las fichas cuyo número o nombre encajan con el texto (como el buscador del censo). */
    @Transactional(readOnly = true)
    public Set<UUID> idsPorTexto(String texto) {
        ContextoEntidad.entidadActivaObligatoria();
        Set<UUID> ids = new HashSet<>();
        FiltroCenso filtro = FiltroCenso.basico(texto, FiltroEstado.TODOS, OrdenCenso.NUMERO, null);
        for (int pagina = 0; pagina < MAX_PAGINAS_BUSQUEDA; pagina++) {
            PaginaHermanos datos = fichas.listar(filtro, pagina);
            datos.elementos().stream().map(HermanoListado::id).forEach(ids::add);
            if ((long) (pagina + 1) * datos.tamano() >= datos.total()) {
                break;
            }
        }
        return ids;
    }
}

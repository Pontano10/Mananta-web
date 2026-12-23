package es.mananta.secretaria;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.secretaria.api.Asistencia;
import es.mananta.secretaria.api.ConvocatoriaCelebrada;
import es.mananta.secretaria.api.EstadoConvocatoria;
import es.mananta.secretaria.api.PaginaConvocatorias;
import es.mananta.secretaria.api.PaginaConvocatoriasCelebradas;
import es.mananta.secretaria.api.PresentesConvocatoria;

/**
 * Lo que Tesorería necesita de la asistencia para cobrar un acto (S49): qué convocatorias están celebradas y
 * quién estuvo presente. No da datos personales: solo ids de ficha y recuentos.
 */
@Service
public class AsistenciaCobroService {

    private final ConvocatoriasService convocatorias;
    private final ConvocatoriaRepository repositorio;
    private final ConvocadoRepository convocados;

    AsistenciaCobroService(ConvocatoriasService convocatorias, ConvocatoriaRepository repositorio,
            ConvocadoRepository convocados) {
        this.convocatorias = convocatorias;
        this.repositorio = repositorio;
        this.convocados = convocados;
    }

    /** Convocatorias celebradas de la entidad activa, de la más reciente a la más antigua. */
    @Transactional(readOnly = true)
    public PaginaConvocatoriasCelebradas celebradas(int pagina) {
        PaginaConvocatorias p = convocatorias.listar(EstadoConvocatoria.CELEBRADA, null, pagina);
        List<ConvocatoriaCelebrada> elementos = p.elementos().stream()
                .map(c -> new ConvocatoriaCelebrada(c.id(), c.titulo(), c.fecha(), c.presentes())).toList();
        return new PaginaConvocatoriasCelebradas(elementos, p.pagina(), p.tamano(), p.total());
    }

    /** Presentes de una convocatoria de la entidad activa; vacío si no existe, es de otra entidad o está cancelada. */
    @Transactional(readOnly = true)
    public Optional<PresentesConvocatoria> presentes(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return repositorio.findById(id).map(this::presentes);
    }

    /**
     * Igual que {@link #presentes(UUID)}, pero bloquea la convocatoria hasta el final de la transacción para que
     * nadie reabra la asistencia mientras se emiten los recibos.
     */
    @Transactional
    public Optional<PresentesConvocatoria> presentesBloqueando(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return repositorio.bloquear(id).map(this::presentes);
    }

    private PresentesConvocatoria presentes(Convocatoria c) {
        if (c.getEstado() == EstadoConvocatoria.CANCELADA || c.getEstado() == EstadoConvocatoria.BORRADOR) {
            return null;
        }
        List<Convocado> presentes = convocados.deLaConvocatoria(c.getId()).stream()
                .filter(v -> v.getAsistencia() == Asistencia.PRESENTE).toList();
        List<UUID> hermanos = presentes.stream().map(Convocado::getHermanoId).filter(Objects::nonNull).toList();
        return new PresentesConvocatoria(c.getId(), c.getTitulo(),
                c.getPrimera().atZone(ConvocatoriasService.MADRID).toLocalDate(),
                c.getEstado() == EstadoConvocatoria.CELEBRADA, hermanos, presentes.size() - hermanos.size());
    }
}

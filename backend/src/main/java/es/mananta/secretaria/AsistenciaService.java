package es.mananta.secretaria;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.secretaria.api.Asistencia;
import es.mananta.secretaria.api.CambioAsistencia;
import es.mananta.secretaria.api.ConvocatoriaDetalle;
import es.mananta.secretaria.api.EstadoConvocatoria;

/**
 * Asistencia y quórum de una convocatoria (S24). La asistencia se registra desde el día de la reunión hasta
 * que se cierra; al cerrarla la convocatoria pasa a celebrada y la lista queda fija (se puede reabrir).
 */
@Service
public class AsistenciaService {

    private static final String RECURSO = "convocatoria";

    private final ConvocatoriasService convocatorias;
    private final ConvocadoRepository convocados;
    private final ConvocatoriaRepository repositorio;
    private final Auditor auditor;
    private final ActaRepository actas;

    AsistenciaService(ConvocatoriasService convocatorias, ConvocadoRepository convocados,
            ConvocatoriaRepository repositorio, Auditor auditor, ActaRepository actas) {
        this.convocatorias = convocatorias;
        this.convocados = convocados;
        this.repositorio = repositorio;
        this.auditor = auditor;
        this.actas = actas;
    }

    /** Marca la asistencia de varios convocados. Un convocado de otra convocatoria da {@code 422}. */
    @Transactional
    public ConvocatoriaDetalle marcar(UUID id, List<CambioAsistencia> cambios) {
        Convocatoria c = convocatorias.bloqueada(id);
        if (!ConvocatoriasService.asistenciaAbierta(c)) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        Map<UUID, Convocado> lista = convocados.deLaConvocatoria(id).stream()
                .collect(Collectors.toMap(Convocado::getId, Function.identity()));
        if (!lista.keySet().containsAll(cambios.stream().map(CambioAsistencia::convocadoId).toList())) {
            throw ExcepcionNegocio.campoInvalido("cambios", "Algún convocado no es de esta convocatoria.");
        }
        cambios.forEach(cambio -> lista.get(cambio.convocadoId()).marcar(cambio.asistencia()));
        convocados.saveAllAndFlush(lista.values());
        c.tocar(ConvocatoriasService.quien());
        c = repositorio.saveAndFlush(c);
        long presentes = lista.values().stream().filter(v -> v.getAsistencia() == Asistencia.PRESENTE).count();
        auditor.registrar("convocatoria.asistencia", RECURSO, id, Map.of("cambios", cambios.size(),
                "presentes", presentes));
        return convocatorias.detalle(c);
    }

    /** Cambia el quórum exigido. No se puede en una convocatoria celebrada o cancelada. */
    @Transactional
    public ConvocatoriaDetalle cambiarQuorum(UUID id, Integer primera, int segunda) {
        Convocatoria c = convocatorias.bloqueada(id);
        if (c.getEstado() != EstadoConvocatoria.BORRADOR && c.getEstado() != EstadoConvocatoria.CONVOCADA) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        c.cambiarQuorum(primera, segunda, ConvocatoriasService.quien());
        c = repositorio.saveAndFlush(c);
        auditor.registrar("convocatoria.quorum", RECURSO, id, Map.of("primera", primera == null ? "mitad_mas_uno" : primera,
                "segunda", segunda));
        return convocatorias.detalle(c);
    }

    /** Cierra la asistencia: la convocatoria pasa a celebrada. */
    @Transactional
    public ConvocatoriaDetalle cerrar(UUID id) {
        Convocatoria c = convocatorias.bloqueada(id);
        if (!ConvocatoriasService.asistenciaAbierta(c)) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        c.cerrar(ConvocatoriasService.quien());
        c = repositorio.saveAndFlush(c);
        ConvocatoriaDetalle detalle = convocatorias.detalle(c);
        auditor.registrar("convocatoria.cerrar", RECURSO, id, Map.of("presentes", detalle.quorum().presentes(),
                "quorum", detalle.quorum().resultado()));
        return detalle;
    }

    /** Reabre la asistencia de una convocatoria celebrada mientras no tenga acta ({@code 409 con_acta}). */
    @Transactional
    public ConvocatoriaDetalle reabrir(UUID id) {
        Convocatoria c = convocatorias.bloqueada(id);
        if (c.getEstado() != EstadoConvocatoria.CELEBRADA) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        if (actas.existsByConvocatoriaId(id)) {
            throw new ExcepcionNegocio(CodigoError.CON_ACTA);
        }
        c.reabrir(ConvocatoriasService.quien());
        c = repositorio.saveAndFlush(c);
        auditor.registrar("convocatoria.reabrir", RECURSO, id, Map.of());
        return convocatorias.detalle(c);
    }
}

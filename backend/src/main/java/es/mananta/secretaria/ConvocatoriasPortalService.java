package es.mananta.secretaria;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.MembresiaService;
import es.mananta.calendario.api.TipoActoResumen;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.secretaria.api.Confirmacion;
import es.mananta.secretaria.api.ConvocatoriaPortal;
import es.mananta.secretaria.api.ConvocatoriasPortal;
import es.mananta.secretaria.api.EstadoConvocatoria;

/**
 * Convocatorias en el portal (S24). Cada persona ve solo aquellas en las que está convocada, por su ficha o
 * por su acceso, que salen de la sesión. Lo demás responde el mismo {@code 404} que lo que no existe.
 */
@Service
public class ConvocatoriasPortalService {

    static final int PASADAS = 20;
    /** Valor que no coincide con ningún id, para «sin ficha» en la consulta. */
    private static final UUID NINGUNO = new UUID(0L, 0L);

    private final ConvocatoriaRepository convocatorias;
    private final ConvocadoRepository convocados;
    private final ConvocatoriasService gestion;
    private final MembresiaService membresias;
    private final Auditor auditor;

    ConvocatoriasPortalService(ConvocatoriaRepository convocatorias, ConvocadoRepository convocados,
            ConvocatoriasService gestion, MembresiaService membresias, Auditor auditor) {
        this.convocatorias = convocatorias;
        this.convocados = convocados;
        this.gestion = gestion;
        this.membresias = membresias;
        this.auditor = auditor;
    }

    /** Próximas (de hoy en adelante y no celebradas), de la más cercana a la más lejana, y las 20 últimas pasadas. */
    @Transactional(readOnly = true)
    public ConvocatoriasPortal mias() {
        ContextoEntidad.entidadActivaObligatoria();
        Persona yo = yo();
        Map<UUID, TipoActoResumen> tipos = gestion.tipos();
        Instant hoy = ConvocatoriasService.hoy().atStartOfDay(ConvocatoriasService.MADRID).toInstant();
        List<Convocatoria> todas = convocatorias.deLaPersona(yo.hermano(), yo.usuario());
        List<ConvocatoriaPortal> proximas = todas.stream()
                .filter(c -> c.getEstado() != EstadoConvocatoria.CELEBRADA && !c.getPrimera().isBefore(hoy))
                .sorted(java.util.Comparator.comparing(Convocatoria::getPrimera))
                .map(c -> vista(c, tipos, yo, false)).toList();
        List<ConvocatoriaPortal> pasadas = todas.stream()
                .filter(c -> c.getEstado() == EstadoConvocatoria.CELEBRADA || c.getPrimera().isBefore(hoy))
                .limit(PASADAS).map(c -> vista(c, tipos, yo, false)).toList();
        return new ConvocatoriasPortal(proximas, pasadas);
    }

    @Transactional(readOnly = true)
    public ConvocatoriaPortal detalle(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        Persona yo = yo();
        return vista(visible(id, yo), gestion.tipos(), yo, true);
    }

    /** «Asistiré» / «No asistiré», hasta la hora de la primera convocatoria; después o cancelada, {@code 409}. */
    @Transactional
    public ConvocatoriaPortal confirmar(UUID id, Confirmacion confirmacion) {
        ContextoEntidad.entidadActivaObligatoria();
        Persona yo = yo();
        Convocatoria c = visible(id, yo);
        if (!puedeConfirmar(c)) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        List<Convocado> mios = convocados.dePersona(c.getId(), yo.hermano(), yo.usuario());
        mios.forEach(v -> v.confirmar(confirmacion));
        convocados.saveAllAndFlush(mios);
        auditor.registrar("convocatoria.confirmar", "convocatoria", id, Map.of("confirmacion", confirmacion));
        return vista(c, gestion.tipos(), yo, true);
    }

    private Convocatoria visible(UUID id, Persona yo) {
        Convocatoria c = convocatorias.findById(id).filter(x -> x.getEstado() != EstadoConvocatoria.BORRADOR)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        if (convocados.dePersona(c.getId(), yo.hermano(), yo.usuario()).isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        return c;
    }

    private static boolean puedeConfirmar(Convocatoria c) {
        return c.getEstado() == EstadoConvocatoria.CONVOCADA && Instant.now().isBefore(c.getPrimera());
    }

    private ConvocatoriaPortal vista(Convocatoria c, Map<UUID, TipoActoResumen> tipos, Persona yo, boolean conPuntos) {
        ZonedDateTime primera = c.getPrimera().atZone(ConvocatoriasService.MADRID);
        Confirmacion mia = convocados.dePersona(c.getId(), yo.hermano(), yo.usuario()).stream()
                .map(Convocado::getConfirmacion).filter(x -> x != null).findFirst().orElse(null);
        TipoActoResumen tipo = tipos.get(c.getTipoActoId());
        return new ConvocatoriaPortal(c.getId(), c.getTitulo(), tipo == null ? null : tipo.nombre(),
                primera.toLocalDate(), primera.toLocalTime(), ConvocatoriasService.horaSegunda(c), c.getPrimera(),
                c.getLugar(), c.getObservaciones(), conPuntos ? gestion.textosPuntos(c.getId()) : List.of(),
                c.getEstado(), mia, puedeConfirmar(c));
    }

    private Persona yo() {
        UUID usuario = ContextoEntidad.usuario()
                .orElseThrow(() -> new IllegalStateException("El portal exige una persona en el contexto"));
        return new Persona(membresias.hermanoDeLaSesion().orElse(NINGUNO), usuario);
    }

    private record Persona(UUID hermano, UUID usuario) {
    }
}

package es.mananta.calendario;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.MembresiaService;
import es.mananta.acceso.PerfilService;
import es.mananta.acceso.api.TipoPerfil;
import es.mananta.calendario.api.EventoVista;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;

/**
 * Calendario en el portal del hermano (S22). Ve los eventos para todos y, si tiene cargo (algún perfil
 * distinto de Hermano en su membresía activa), también los «solo cargos». Los perfiles salen de la sesión
 * en cada petición, nunca del navegador. Lo que no le corresponde responde el mismo {@code 404} que lo que
 * no existe.
 */
@Service
public class CalendarioPortalService {

    static final int PROXIMOS = 3;
    private static final String HERMANO = "HERMANO";

    private final EventoRepository eventos;
    private final EventosService gestion;
    private final MembresiaService membresias;
    private final PerfilService perfiles;

    CalendarioPortalService(EventoRepository eventos, EventosService gestion, MembresiaService membresias,
            PerfilService perfiles) {
        this.eventos = eventos;
        this.gestion = gestion;
        this.membresias = membresias;
        this.perfiles = perfiles;
    }

    @Transactional(readOnly = true)
    public List<EventoVista> enRango(LocalDate desde, LocalDate hasta) {
        ContextoEntidad.entidadActivaObligatoria();
        return gestion.enRango(desde, hasta, conCargo());
    }

    @Transactional(readOnly = true)
    public EventoVista detalle(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        Evento evento = eventos.visible(id, conCargo()).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        return gestion.vistas(List.of(evento)).get(0);
    }

    /** Los próximos 3 eventos no cancelados que puedo ver, para la tarjeta del inicio del portal. */
    @Transactional(readOnly = true)
    public List<EventoVista> proximos() {
        ContextoEntidad.entidadActivaObligatoria();
        return gestion.vistas(eventos.proximos(Instant.now(), conCargo(), PageRequest.of(0, PROXIMOS)));
    }

    /** ¿Tiene la persona de la sesión algún perfil distinto de Hermano en la entidad activa? */
    private boolean conCargo() {
        Set<UUID> mios = membresias.perfilesDeLaSesion();
        if (mios.isEmpty()) {
            return false;
        }
        return perfiles.perfiles().stream().filter(p -> mios.contains(p.id()))
                .anyMatch(p -> !(p.tipo() == TipoPerfil.BASE && HERMANO.equals(p.codigo())));
    }
}

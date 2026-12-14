package es.mananta.acceso;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.EntidadResumen;
import es.mananta.entidad.api.EstadoEntidad;

/** Entidades a las que pertenece cada persona (ADR-0003). */
@Service
public class MembresiaService {

    private final MembresiaRepository membresias;
    private final EntidadService entidades;

    MembresiaService(MembresiaRepository membresias, EntidadService entidades) {
        this.membresias = membresias;
        this.entidades = entidades;
    }

    /** Entidades en las que la persona puede entrar: membresía activa y entidad no suspendida. */
    @Transactional(readOnly = true)
    public List<EntidadResumen> entidadesDe(UUID usuarioId) {
        return entidades.buscar(membresias.entidadesActivas(usuarioId)).stream()
                .filter(entidad -> entidad.estado().permiteEntrar())
                .toList();
    }

    /**
     * La entidad, si la persona tiene en ella una membresía activa (aunque la entidad esté
     * {@link EstadoEntidad#SUSPENDIDA}: lo decide quien llama). Vacío si no pertenece o no existe.
     */
    @Transactional(readOnly = true)
    public Optional<EntidadResumen> entidadConMembresia(UUID usuarioId, UUID entidadId) {
        if (!membresias.existsByUsuarioIdAndEntidadIdAndEstado(usuarioId, entidadId, EstadoMembresia.ACTIVA)) {
            return Optional.empty();
        }
        return entidades.buscar(entidadId);
    }

    /**
     * Permisos efectivos ({@code MODULO:NIVEL}) de la persona en la entidad (ADR-0004). Hasta la matriz
     * de S12 solo cuentan los permisos fijos del Administrador.
     */
    @Transactional(readOnly = true)
    public Set<String> permisosEfectivos(UUID usuarioId, UUID entidadId) {
        return CatalogoPerfiles.permisosFijos(membresias.codigosDePerfiles(usuarioId, entidadId));
    }
}

package es.mananta.acceso;

import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.api.PersonaConPerfil;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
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
     * Ficha de hermano de la persona de la sesión en la entidad activa (S20): la de su membresía activa.
     * Vacío si no hay entidad activa, si no pertenece o si su acceso no está vinculado a una ficha. Nunca
     * depende de un dato que mande el navegador.
     */
    @Transactional(readOnly = true)
    public Optional<UUID> hermanoDeLaSesion() {
        Optional<UUID> usuario = ContextoEntidad.usuario();
        Optional<UUID> entidad = ContextoEntidad.entidadActiva();
        if (usuario.isEmpty() || entidad.isEmpty()) {
            return Optional.empty();
        }
        return membresias.hermanoVinculado(usuario.get(), entidad.get());
    }

    /**
     * Persona con acceso activo vinculado hoy a la ficha en la entidad activa (E8), para avisarle. Vacío si la
     * ficha no tiene acceso o no hay entidad activa.
     */
    @Transactional(readOnly = true)
    public Optional<UUID> usuarioVinculadoA(UUID hermanoId) {
        return ContextoEntidad.entidadActiva()
                .flatMap(entidad -> membresias.usuariosVinculados(hermanoId, entidad).stream().findFirst());
    }

    /**
     * Perfiles de la persona de la sesión en la entidad activa (S21), para decidir qué anuncios ve. Vacío
     * si no hay entidad activa o no pertenece. Se calcula en cada petición.
     */
    @Transactional(readOnly = true)
    public Set<UUID> perfilesDeLaSesion() {
        Optional<UUID> usuario = ContextoEntidad.usuario();
        Optional<UUID> entidad = ContextoEntidad.entidadActiva();
        if (usuario.isEmpty() || entidad.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(membresias.perfilesDe(usuario.get(), entidad.get()));
    }

    /**
     * Personas con membresía activa en la entidad activa que tienen alguno de los perfiles (S21): para el
     * aviso por correo de un anuncio. Sin repetir personas.
     */
    @Transactional(readOnly = true)
    public List<PersonaConPerfil> personasConPerfiles(Collection<UUID> perfiles) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (perfiles.isEmpty()) {
            return List.of();
        }
        return membresias.personasConPerfiles(entidad, List.copyOf(perfiles)).stream()
                .map(fila -> new PersonaConPerfil((UUID) fila[0], (UUID) fila[1], (String) fila[2], (String) fila[3]))
                .toList();
    }

    /**
     * Personas con membresía activa en la entidad activa cuyo permiso efectivo en el módulo es exactamente el nivel
     * pedido o superior (S34: aviso de vencimientos a quien puede pagar). Se calcula en el momento.
     */
    @Transactional(readOnly = true)
    public List<PersonaConPerfil> personasConPermiso(Modulo modulo, NivelPermiso nivel) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return membresias.personasActivas(entidad).stream()
                .map(fila -> new PersonaConPerfil((UUID) fila[0], (UUID) fila[1], (String) fila[2], (String) fila[3]))
                .filter(persona -> permisosEfectivos(persona.usuarioId(), entidad).stream()
                        .filter(p -> p.startsWith(modulo.name() + ":"))
                        .map(p -> NivelPermiso.valueOf(p.substring(modulo.name().length() + 1)))
                        .anyMatch(n -> n.compareTo(nivel) >= 0))
                .toList();
    }

    /**
     * Personas con membresía activa en la entidad activa que tienen el perfil Administrador (S40: avisos de impago
     * de la cuota de Mananta).
     */
    @Transactional(readOnly = true)
    public List<PersonaConPerfil> administradores() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return membresias.personasActivas(entidad).stream()
                .map(fila -> new PersonaConPerfil((UUID) fila[0], (UUID) fila[1], (String) fila[2], (String) fila[3]))
                .filter(persona -> membresias.codigosDePerfiles(persona.usuarioId(), entidad)
                        .contains(CatalogoPerfiles.ADMINISTRADOR))
                .toList();
    }

    /**
     * Permisos efectivos ({@code MODULO:NIVEL}) de la persona en la entidad (ADR-0004): los fijos de sus
     * perfiles más, en cada módulo, el nivel más alto que le dé la matriz entre todos ellos. Se calcula en
     * cada petición, así que un cambio de la matriz o de los perfiles se aplica en la siguiente.
     */
    @Transactional(readOnly = true)
    public Set<String> permisosEfectivos(UUID usuarioId, UUID entidadId) {
        Map<Modulo, NivelPermiso> maximo = new EnumMap<>(Modulo.class);
        Stream.concat(
                CatalogoPerfiles.permisosFijos(membresias.codigosDePerfiles(usuarioId, entidadId)).stream(),
                membresias.permisosDeMatriz(usuarioId, entidadId).stream())
                .forEach(permiso -> {
                    String[] partes = permiso.split(":");
                    maximo.merge(Modulo.valueOf(partes[0]), NivelPermiso.valueOf(partes[1]),
                            (a, b) -> a.compareTo(b) >= 0 ? a : b);
                });
        return maximo.entrySet().stream().map(e -> e.getValue().de(e.getKey())).collect(Collectors.toUnmodifiableSet());
    }
}

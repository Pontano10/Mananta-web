package es.mananta.censo;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.api.ContactoHermano;
import es.mananta.censo.api.DatosFiscalesHermano;
import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.FichaContacto;
import es.mananta.censo.api.FiltroCenso;
import es.mananta.censo.api.FiltroEstado;
import es.mananta.censo.api.OrdenCenso;
import es.mananta.censo.api.HermanoReferencia;
import es.mananta.comun.multientidad.ContextoEntidad;

/**
 * Lo que otros módulos necesitan del censo para dirigirse a hermanos (S21, tablón): referencias sin datos
 * sensibles, quién sigue activo y el correo de la ficha. Todo de la entidad activa (filtro común).
 */
@Service
public class ContactosCensoService {

    /** Resultados como mucho de una búsqueda de destinatarios. */
    public static final int MAX_BUSQUEDA = 20;

    private final HermanoRepository hermanos;
    private final HermanoService fichas;

    ContactosCensoService(HermanoRepository hermanos, HermanoService fichas) {
        this.hermanos = hermanos;
        this.fichas = fichas;
    }

    /**
     * Hermanos activos que encajan con el texto (número o parte del nombre, como en el censo), por número,
     * como mucho {@value #MAX_BUSQUEDA}. Solo número y nombre: sin datos sensibles.
     */
    @Transactional(readOnly = true)
    public List<HermanoReferencia> buscarActivos(String texto) {
        ContextoEntidad.entidadActivaObligatoria();
        return fichas.listar(FiltroCenso.basico(texto, FiltroEstado.ACTIVO, OrdenCenso.NUMERO, null), 0).elementos()
                .stream().limit(MAX_BUSQUEDA)
                .map(h -> new HermanoReferencia(h.id(), h.numero(), h.nombre(), h.apellido1(), h.apellido2(), h.estado()))
                .toList();
    }

    /** Ids de los indicados que son hermanos activos de la entidad activa. */
    @Transactional(readOnly = true)
    public Set<UUID> activos(Collection<UUID> ids) {
        ContextoEntidad.entidadActivaObligatoria();
        if (ids.isEmpty()) {
            return Set.of();
        }
        return hermanos.findByIdInAndEstado(ids, EstadoHermano.ACTIVO).stream().map(Hermano::getId)
                .collect(Collectors.toUnmodifiableSet());
    }

    /** Referencias (número y nombre) de los indicados que son de la entidad activa, por número. */
    @Transactional(readOnly = true)
    public List<HermanoReferencia> referencias(Collection<UUID> ids) {
        ContextoEntidad.entidadActivaObligatoria();
        if (ids.isEmpty()) {
            return List.of();
        }
        return hermanos.findByIdIn(ids).stream().sorted(Comparator.comparingInt(Hermano::getNumero))
                .map(HermanoService::referencia).toList();
    }

    /** Hermanos activos indicados, con el correo de su ficha (o {@code null}). */
    @Transactional(readOnly = true)
    public List<ContactoHermano> contactosActivos(Collection<UUID> ids) {
        ContextoEntidad.entidadActivaObligatoria();
        if (ids.isEmpty()) {
            return List.of();
        }
        return hermanos.findByIdInAndEstado(ids, EstadoHermano.ACTIVO).stream().map(ContactosCensoService::contacto).toList();
    }

    /** Todos los hermanos activos con correo en su ficha. */
    @Transactional(readOnly = true)
    public List<ContactoHermano> activosConCorreo() {
        ContextoEntidad.entidadActivaObligatoria();
        return hermanos.conCorreo(EstadoHermano.ACTIVO).stream().map(ContactosCensoService::contacto).toList();
    }

    /** Nombre, DNI y domicilio de un hermano de la entidad activa (de alta o de baja), para Donativos (S41). */
    @Transactional(readOnly = true)
    public java.util.Optional<DatosFiscalesHermano> datosFiscales(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return hermanos.findByIdIn(List.of(id)).stream().findFirst()
                .map(h -> new DatosFiscalesHermano(h.getId(), h.getNombre(), h.getApellido1(), h.getApellido2(),
                        h.getDni(), h.getDireccion(), h.getCodigoPostal(), h.getLocalidad(), h.getEmail()));
    }

    /** Fecha de nacimiento de los indicados que son de la entidad activa y la tienen (S42, menores en el 182). */
    @Transactional(readOnly = true)
    public java.util.Map<UUID, java.time.LocalDate> fechasNacimiento(Collection<UUID> ids) {
        ContextoEntidad.entidadActivaObligatoria();
        if (ids.isEmpty()) {
            return java.util.Map.of();
        }
        return hermanos.findByIdIn(ids).stream().filter(h -> h.getFechaNacimiento() != null)
                .collect(Collectors.toUnmodifiableMap(Hermano::getId, Hermano::getFechaNacimiento));
    }

    /** Número de hermanos activos de la entidad activa. */
    @Transactional(readOnly = true)
    public long contarActivos() {
        ContextoEntidad.entidadActivaObligatoria();
        return hermanos.countByEstado(EstadoHermano.ACTIVO);
    }

    /** Todos los hermanos activos, por número, con su nombre completo y el correo de la ficha (S24). */
    @Transactional(readOnly = true)
    public List<FichaContacto> fichasActivas() {
        ContextoEntidad.entidadActivaObligatoria();
        return hermanos.findByEstadoOrderByNumero(EstadoHermano.ACTIVO).stream().map(ContactosCensoService::ficha)
                .toList();
    }

    /** Los indicados que son hermanos activos de la entidad activa, por número (S24). */
    @Transactional(readOnly = true)
    public List<FichaContacto> fichasActivas(Collection<UUID> ids) {
        ContextoEntidad.entidadActivaObligatoria();
        if (ids.isEmpty()) {
            return List.of();
        }
        return hermanos.findByIdInAndEstado(ids, EstadoHermano.ACTIVO).stream()
                .sorted(Comparator.comparingInt(Hermano::getNumero)).map(ContactosCensoService::ficha).toList();
    }

    private static FichaContacto ficha(Hermano h) {
        String completo = java.util.stream.Stream.of(h.getNombre(), h.getApellido1(), h.getApellido2())
                .filter(parte -> parte != null && !parte.isBlank()).collect(Collectors.joining(" "));
        return new FichaContacto(h.getId(), h.getNumero(), completo, h.getNombre(), h.getEmail());
    }

    private static ContactoHermano contacto(Hermano h) {
        return new ContactoHermano(h.getId(), h.getNombre(), h.getEmail());
    }
}

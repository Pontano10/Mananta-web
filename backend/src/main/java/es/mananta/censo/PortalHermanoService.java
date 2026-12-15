package es.mananta.censo;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.api.DependienteVista;
import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.InicioPortal;
import es.mananta.censo.api.MisDatos;
import es.mananta.censo.api.PersonaPortal;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;

/**
 * Portal del hermano (S20): solo lo suyo. La ficha sale siempre de la membresía activa de la sesión en la
 * entidad activa ({@link FichaDeLaSesion}), nunca de un id del navegador. De otros
 * hermanos solo ve a los activos de los que es pagador, con datos reducidos; cualquier otro id responde
 * {@code 404 no_encontrado}, exista o no. Leer los datos propios no se audita: es el interesado.
 */
@Service
public class PortalHermanoService {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final FichaDeLaSesion sesion;
    private final HermanoRepository hermanos;
    private final CategoriasCuotaService categorias;
    private final MandatosService mandatos;
    private final SolicitudCambioService solicitudes;

    PortalHermanoService(FichaDeLaSesion sesion, HermanoRepository hermanos, CategoriasCuotaService categorias,
            MandatosService mandatos, SolicitudCambioService solicitudes) {
        this.sesion = sesion;
        this.hermanos = hermanos;
        this.categorias = categorias;
        this.mandatos = mandatos;
        this.solicitudes = solicitudes;
    }

    /** Resumen del inicio; sin ficha vinculada, vacío (la pantalla explica qué hacer). */
    @Transactional(readOnly = true)
    public InicioPortal inicio() {
        Hermano yo = sesion.opcional().orElse(null);
        if (yo == null) {
            return new InicioPortal(null, null, List.of(), null);
        }
        return new InicioPortal(persona(yo), pagador(yo), dependientes(yo).stream().map(PortalHermanoService::persona).toList(),
                solicitudes.ultimaDe(yo.getId()));
    }

    /** Mi ficha, con DNI e IBAN enmascarados. */
    @Transactional(readOnly = true)
    public MisDatos misDatos() {
        Hermano h = sesion.obligatoria();
        LocalDate hoy = LocalDate.now(MADRID);
        return new MisDatos(h.getNumero(), h.getNombre(), h.getApellido1(), h.getApellido2(), finalDe(h.getDni()),
                h.getFechaNacimiento(), h.getFechaAlta(),
                CalculoAntiguedad.antiguedad(h.getFechaAntiguedad(), h.getFechaBaja(), hoy), categoria(h), h.getEmail(),
                h.getTelefono(), h.getDireccion(), h.getCodigoPostal(), h.getLocalidad(), h.getProvincia(),
                h.ibanFinal(), mandatos.vigente(h.getId()).isPresent(), pagador(h));
    }

    /** Hermanos activos de los que soy pagador, por número. */
    @Transactional(readOnly = true)
    public List<DependienteVista> familia() {
        return dependientes(sesion.obligatoria()).stream().map(this::dependiente).toList();
    }

    /** Uno de mis dependientes. Cualquier otro id, {@code 404} igual que si no existiera. */
    @Transactional(readOnly = true)
    public DependienteVista dependiente(UUID id) {
        Hermano yo = sesion.obligatoria();
        return dependientes(yo).stream()
                .filter(h -> h.getId().equals(id))
                .findFirst()
                .map(this::dependiente)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private List<Hermano> dependientes(Hermano yo) {
        return hermanos.findByPagadorIdOrderByNumero(yo.getId()).stream()
                .filter(h -> h.getEstado() == EstadoHermano.ACTIVO)
                .toList();
    }

    private DependienteVista dependiente(Hermano h) {
        return new DependienteVista(h.getId(), h.getNumero(), h.getNombre(), h.getApellido1(), h.getApellido2(),
                h.getFechaNacimiento(), h.getFechaAlta(),
                CalculoAntiguedad.antiguedad(h.getFechaAntiguedad(), h.getFechaBaja(), LocalDate.now(MADRID)),
                categoria(h));
    }

    private PersonaPortal pagador(Hermano h) {
        return h.getPagadorId() == null ? null : hermanos.findById(h.getPagadorId()).map(PortalHermanoService::persona)
                .orElse(null);
    }

    private String categoria(Hermano h) {
        CategoriaCuota c = categorias.buscarOpcional(h.getCategoriaCuotaId());
        return c == null ? null : c.getNombre();
    }

    private static PersonaPortal persona(Hermano h) {
        return new PersonaPortal(h.getId(), h.getNumero(), h.getNombre(), h.getApellido1(), h.getApellido2());
    }

    /** Últimos 4 caracteres (p. ej. «678Z» de un DNI). */
    private static String finalDe(String valor) {
        return valor == null || valor.length() < 4 ? null : valor.substring(valor.length() - 4);
    }
}

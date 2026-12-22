package es.mananta.entidad;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.api.AparienciaEntidad;
import es.mananta.entidad.api.DatosEntidad;
import es.mananta.entidad.api.EntidadDetalle;
import es.mananta.entidad.api.EntidadListada;
import es.mananta.entidad.api.EntidadResumen;
import es.mananta.entidad.api.EstadoEntidad;
import es.mananta.entidad.api.FiltroEntidades;
import es.mananta.entidad.api.InicioEjercicio;
import es.mananta.entidad.api.Logotipo;
import es.mananta.entidad.api.ReglaAntiguedad;
import es.mananta.entidad.api.TipoEntidad;

/**
 * Consulta de entidades para el resto de módulos y operaciones de alta y gestión que usa la
 * plataforma (S08). La autorización (solo SuperAdmin) y la auditoría las pone quien llama.
 */
@Service
public class EntidadService {

    private static final int LONGITUD_SLUG = 80;

    private final EntidadRepository entidades;
    private final ModuloService modulos;

    EntidadService(EntidadRepository entidades, ModuloService modulos) {
        this.entidades = entidades;
        this.modulos = modulos;
    }

    /** Colores, logotipo, módulos opcionales activos (S10) y nombre de la sede (S11), para {@code /api/yo}. */
    @Transactional(readOnly = true)
    public Optional<AparienciaEntidad> apariencia() {
        return ContextoEntidad.entidadActiva()
                .flatMap(entidades::findById)
                .map(e -> new AparienciaEntidad(e.getColorPrimario(), e.getColorSecundario(), logoUrl(e),
                        modulos.activos(), e.getNombreSede()));
    }

    /** Ruta del logotipo con su versión, para que el navegador no muestre uno antiguo; o {@code null}. */
    static String logoUrl(Entidad entidad) {
        UUID fichero = entidad.getLogoFicheroId();
        return fichero == null ? null : Logotipo.RUTA + "?v=" + fichero;
    }

    /** Día y mes en que empieza el ejercicio de la entidad activa (S10, usado por Tesorería en S27). */
    @Transactional(readOnly = true)
    public InicioEjercicio inicioEjercicio() {
        UUID id = ContextoEntidad.entidadActivaObligatoria();
        return entidades.findById(id).map(e -> new InicioEjercicio(e.getInicioEjercicioMes(), e.getInicioEjercicioDia()))
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    /** Regla de antigüedad de la entidad activa (S16). */
    @Transactional(readOnly = true)
    public ReglaAntiguedad reglaAntiguedad() {
        UUID id = ContextoEntidad.entidadActivaObligatoria();
        return entidades.findById(id).map(Entidad::getReglaAntiguedad)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    @Transactional(readOnly = true)
    public Optional<EntidadResumen> buscar(UUID id) {
        return entidades.findById(id).map(Entidad::resumen);
    }

    /**
     * La entidad con su fila bloqueada hasta el final de la transacción en curso, para decidir un cambio de estado con
     * el estado de verdad (revisión de impagos, E9). Llamar dentro de una transacción.
     */
    @Transactional
    public Optional<EntidadResumen> bloquear(UUID id) {
        return entidades.bloquear(id).map(Entidad::resumen);
    }

    /** Las entidades indicadas que existen, ordenadas por nombre. */
    @Transactional(readOnly = true)
    public List<EntidadResumen> buscar(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return entidades.findAllById(ids).stream()
                .map(Entidad::resumen)
                .sorted(Comparator.comparing(EntidadResumen::nombre, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<EntidadDetalle> detalle(UUID id) {
        return entidades.findById(id).map(Entidad::detalle);
    }

    @Transactional(readOnly = true)
    public Page<EntidadListada> listar(FiltroEntidades filtro, Pageable pagina) {
        String texto = filtro.texto() == null ? null : filtro.texto().strip().toLowerCase(Locale.ROOT);
        String patron = texto == null || texto.isEmpty() ? null : "%" + escaparLike(texto) + "%";
        return entidades.buscar(patron, filtro.tipo(), filtro.estado(), pagina).map(Entidad::listada);
    }

    /**
     * Da de alta una entidad en {@code PRUEBA}. La dirección corta ({@code slug}) se genera a partir del
     * nombre y no cambia después.
     *
     * @throws ExcepcionNegocio {@code 409 conflicto} si el CIF ya es de otra entidad
     */
    @Transactional
    public EntidadDetalle crear(TipoEntidad tipo, DatosEntidad datos, LocalDate finPrueba) {
        comprobarCifLibre(datos.cif(), null);
        Entidad entidad = new Entidad(tipo, slugLibre(datos.nombre()), datos, finPrueba);
        return entidades.saveAndFlush(entidad).detalle();
    }

    @Transactional
    public EntidadDetalle modificar(UUID id, DatosEntidad datos) {
        Entidad entidad = obligatoria(id);
        comprobarCifLibre(datos.cif(), id);
        entidad.aplicar(datos);
        return entidades.saveAndFlush(entidad).detalle();
    }

    /** Cambia el estado; la fecha de fin de prueba solo se conserva en {@code PRUEBA}. */
    @Transactional
    public EntidadDetalle cambiarEstado(UUID id, EstadoEntidad estado, String motivo, LocalDate finPrueba) {
        // Con la fila bloqueada: no pisa un cambio de estado a la vez (revisión de impagos, fin de prueba).
        Entidad entidad = entidades.bloquear(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        entidad.cambiarEstado(estado, motivo, finPrueba);
        return entidades.saveAndFlush(entidad).detalle();
    }

    /** Entidades en {@code PRUEBA} cuya prueba terminó antes de {@code hoy} (S38). */
    @Transactional(readOnly = true)
    public List<UUID> pruebasVencidas(LocalDate hoy) {
        return entidades.pruebasVencidas(hoy);
    }

    /**
     * Pasa a {@code ACTIVA} una entidad cuya prueba terminó antes de {@code hoy}, con la fila bloqueada. No hace nada
     * si entretanto cambió de estado o de fecha (S38).
     *
     * @return el último día de la prueba si la ha activado; vacío si no
     */
    @Transactional
    public Optional<LocalDate> activarPruebaVencida(UUID id, LocalDate hoy, String motivo) {
        Entidad entidad = entidades.bloquear(id).orElse(null);
        if (entidad == null || entidad.getEstado() != EstadoEntidad.PRUEBA || entidad.getFinPrueba() == null
                || !entidad.getFinPrueba().isBefore(hoy)) {
            return Optional.empty();
        }
        LocalDate fin = entidad.getFinPrueba();
        entidad.cambiarEstado(EstadoEntidad.ACTIVA, motivo, null);
        entidades.saveAndFlush(entidad);
        return Optional.of(fin);
    }

    /** Asigna el fichero de logotipo y devuelve el anterior, para que quien llama lo borre. */
    @Transactional
    public Optional<UUID> asignarLogotipo(UUID id, UUID ficheroId) {
        Entidad entidad = obligatoria(id);
        UUID anterior = entidad.asignarLogotipo(ficheroId);
        entidades.saveAndFlush(entidad);
        return Optional.ofNullable(anterior);
    }

    private Entidad obligatoria(UUID id) {
        return entidades.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private void comprobarCifLibre(String cif, UUID id) {
        if (cif != null && entidades.existsByCifAndIdNot(cif, id == null ? new UUID(0L, 0L) : id)) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO, "Ya hay otra entidad con ese CIF.");
        }
    }

    private String slugLibre(String nombre) {
        String base = slug(nombre);
        String candidato = base;
        for (int n = 2; entidades.existsBySlug(candidato); n++) {
            candidato = base + "-" + n;
        }
        return candidato;
    }

    /** «Cofradía de la Humildad» → {@code cofradia-de-la-humildad}. */
    static String slug(String nombre) {
        String sinTildes = Normalizer.normalize(nombre, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        String slug = sinTildes.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
        if (slug.length() > LONGITUD_SLUG) {
            slug = slug.substring(0, LONGITUD_SLUG).replaceAll("-+$", "");
        }
        return slug.isEmpty() ? "entidad" : slug;
    }

    private static String escaparLike(String texto) {
        return texto.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}

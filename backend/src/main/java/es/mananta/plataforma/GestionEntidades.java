package es.mananta.plataforma;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import es.mananta.acceso.PerfilService;
import es.mananta.calendario.TiposActoService;
import es.mananta.censo.CategoriasCuotaService;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.ContenidoFichero;
import es.mananta.comun.ficheros.FicheroInfo;
import es.mananta.comun.ficheros.PoliticaFicheros;
import es.mananta.comun.ficheros.ServicioFicheros;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.DatosEntidad;
import es.mananta.entidad.api.EntidadDetalle;
import es.mananta.entidad.api.EntidadListada;
import es.mananta.entidad.api.EstadoEntidad;
import es.mananta.entidad.api.FiltroEntidades;
import es.mananta.entidad.api.Logotipo;
import es.mananta.suscripcion.ImpagosService;
import es.mananta.suscripcion.SuscripcionService;

/**
 * Alta y gestión de entidades por el SuperAdmin (S08). Todo lo que se hace sobre una entidad (sus
 * perfiles, su logotipo y la auditoría) se hace dentro de esa entidad con
 * {@link ContextoEntidad#ejecutarPara}: el SuperAdmin nunca trabaja «como plataforma» sobre datos de
 * negocio.
 */
@Component
class GestionEntidades {

    /** Logotipo de la entidad: imagen de 1 MB como mucho. */
    static final PoliticaFicheros LOGOTIPO = Logotipo.POLITICA;

    private static final String RECURSO = "entidad";

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final EntidadService entidades;
    private final PerfilService perfiles;
    private final TiposActoService actos;
    private final CategoriasCuotaService categoriasCuota;
    private final ServicioFicheros ficheros;
    private final SuscripcionService suscripciones;
    private final ImpagosService impagos;
    private final Auditor auditor;

    GestionEntidades(EntidadService entidades, PerfilService perfiles, TiposActoService actos,
            CategoriasCuotaService categoriasCuota, ServicioFicheros ficheros, SuscripcionService suscripciones,
            ImpagosService impagos, Auditor auditor) {
        this.suscripciones = suscripciones;
        this.impagos = impagos;
        this.categoriasCuota = categoriasCuota;
        this.entidades = entidades;
        this.perfiles = perfiles;
        this.actos = actos;
        this.ficheros = ficheros;
        this.auditor = auditor;
    }

    public Page<EntidadListada> listar(FiltroEntidades filtro, Pageable pagina) {
        return entidades.listar(filtro, pagina);
    }

    @Transactional(readOnly = true)
    public FichaEntidad ficha(UUID id) {
        EntidadDetalle detalle = obligatoria(id);
        return new FichaEntidad(detalle, ContextoEntidad.ejecutarPara(id, perfiles::perfiles));
    }

    /**
     * Alta con sus perfiles base, cargos y actos del tipo y el plan por defecto (S38), todo en la misma transacción.
     * Sin fecha de fin de prueba, hoy más los días de prueba configurados.
     */
    @Transactional
    public FichaEntidad crear(AltaEntidad alta) {
        LocalDate finPrueba = alta.finPrueba() != null ? alta.finPrueba() : suscripciones.finPruebaPorDefecto();
        EntidadDetalle detalle = entidades.crear(alta.tipo(), alta.datos().datos(), finPrueba);
        suscripciones.darDeAlta(detalle.id());
        return ContextoEntidad.ejecutarPara(detalle.id(), () -> {
            var creados = perfiles.crearPerfilesIniciales(alta.tipo());
            var actosCreados = actos.crearIniciales(alta.tipo());
            categoriasCuota.crearIniciales();
            auditor.registrar("entidad.crear", RECURSO, detalle.id(), Map.of("tipo", alta.tipo(),
                    "estado", detalle.estado(), "perfiles", creados.size(), "actos", actosCreados.size()));
            return new FichaEntidad(detalle, creados);
        });
    }

    @Transactional
    public FichaEntidad modificar(UUID id, FormularioEntidad formulario) {
        EntidadDetalle antes = obligatoria(id);
        DatosEntidad nuevos = formulario.datos();
        EntidadDetalle despues = entidades.modificar(id, nuevos);
        List<String> cambiados = camposCambiados(antes.datos(), nuevos);
        return ContextoEntidad.ejecutarPara(id, () -> {
            if (!cambiados.isEmpty()) {
                // Solo los nombres de los campos: nunca sus valores (IBAN, teléfono…).
                auditor.registrar("entidad.modificar", RECURSO, id, Map.of("campos", String.join(",", cambiados)));
            }
            return new FichaEntidad(despues, perfiles.perfiles());
        });
    }

    @Transactional
    public FichaEntidad cambiarEstado(UUID id, CambioEstado cambio) {
        // Antes de leer el estado: comparte cerrojo con la revisión de impagos y deja constancia del cambio manual (E9).
        impagos.registrarCambioManual(id);
        EntidadDetalle antes = obligatoria(id);
        String motivo = cambio.motivo().strip();
        EntidadDetalle despues = entidades.cambiarEstado(id, cambio.estado(), motivo, cambio.finPrueba());
        suscripciones.registrarCambioEstado(id, antes.estado(), despues.estado(), LocalDate.now(MADRID));
        return ContextoEntidad.ejecutarPara(id, () -> {
            Map<String, Object> detalle = new LinkedHashMap<>();
            detalle.put("anterior", antes.estado());
            detalle.put("nuevo", despues.estado());
            detalle.put("motivo", motivo);
            auditor.registrar("entidad.cambiar_estado", RECURSO, id, detalle);
            return new FichaEntidad(despues, perfiles.perfiles());
        });
    }

    /** Sube el logotipo nuevo y borra el anterior al confirmar. */
    @Transactional
    public FichaEntidad subirLogotipo(UUID id, MultipartFile fichero) {
        obligatoria(id);
        return ContextoEntidad.ejecutarPara(id, () -> {
            FicheroInfo info;
            try (InputStream contenido = fichero.getInputStream()) {
                info = ficheros.guardar(LOGOTIPO, fichero.getOriginalFilename(), contenido);
            } catch (IOException e) {
                throw new UncheckedIOException("No se pudo leer el logotipo subido", e);
            }
            entidades.asignarLogotipo(id, info.id()).ifPresent(anterior -> ficheros.borrar(LOGOTIPO, anterior));
            auditor.registrar("entidad.logotipo", RECURSO, id, Map.of("fichero", info.id()));
            return new FichaEntidad(obligatoria(id), perfiles.perfiles());
        });
    }

    /** Contenido del logotipo; {@code 404} si la entidad no existe o no tiene. */
    @Transactional
    public ContenidoFichero logotipo(UUID id) {
        UUID ficheroId = obligatoria(id).logoFicheroId();
        if (ficheroId == null) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        return ContextoEntidad.ejecutarPara(id, () -> ficheros.abrir(LOGOTIPO, ficheroId));
    }

    private EntidadDetalle obligatoria(UUID id) {
        return entidades.detalle(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    static List<String> camposCambiados(DatosEntidad antes, DatosEntidad despues) {
        List<String> campos = new ArrayList<>();
        comparar(campos, "nombre", antes.nombre(), despues.nombre());
        comparar(campos, "cif", antes.cif(), despues.cif());
        comparar(campos, "direccion", antes.direccion(), despues.direccion());
        comparar(campos, "localidad", antes.localidad(), despues.localidad());
        comparar(campos, "provincia", antes.provincia(), despues.provincia());
        comparar(campos, "codigoPostal", antes.codigoPostal(), despues.codigoPostal());
        comparar(campos, "telefono", antes.telefono(), despues.telefono());
        comparar(campos, "emailContacto", antes.emailContacto(), despues.emailContacto());
        comparar(campos, "colorPrimario", antes.colorPrimario(), despues.colorPrimario());
        comparar(campos, "colorSecundario", antes.colorSecundario(), despues.colorSecundario());
        comparar(campos, "iban", antes.iban(), despues.iban());
        comparar(campos, "acreedorSepa", antes.acreedorSepa(), despues.acreedorSepa());
        comparar(campos, "inicioEjercicio", antes.inicioEjercicioMes() * 100 + antes.inicioEjercicioDia(),
                despues.inicioEjercicioMes() * 100 + despues.inicioEjercicioDia());
        return campos;
    }

    private static void comparar(List<String> campos, String nombre, Object antes, Object despues) {
        if (!Objects.equals(antes, despues)) {
            campos.add(nombre);
        }
    }
}

package es.mananta.entidad;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.ContenidoFichero;
import es.mananta.comun.ficheros.FicheroInfo;
import es.mananta.comun.ficheros.ServicioFicheros;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.api.InicioEjercicioCambiando;
import es.mananta.entidad.api.Logotipo;
import es.mananta.entidad.api.ModuloOpcional;
import es.mananta.entidad.api.ReglaAntiguedad;
import es.mananta.entidad.api.ReglaAntiguedadCambiada;

/**
 * Configuración de la entidad activa por su Administrador (S10). La entidad sale siempre del contexto
 * validado en el servidor: no hay forma de nombrar otra. Cada cambio queda en la auditoría (solo los
 * nombres de los campos, nunca sus valores).
 */
@Component
class ConfiguracionEntidades {

    private static final String RECURSO = "entidad";

    private final EntidadRepository entidades;
    private final ModuloService modulos;
    private final ServicioFicheros ficheros;
    private final Auditor auditor;
    private final ApplicationEventPublisher eventos;

    ConfiguracionEntidades(EntidadRepository entidades, ModuloService modulos, ServicioFicheros ficheros,
            Auditor auditor, ApplicationEventPublisher eventos) {
        this.entidades = entidades;
        this.modulos = modulos;
        this.ficheros = ficheros;
        this.auditor = auditor;
        this.eventos = eventos;
    }

    @Transactional(readOnly = true)
    public ConfiguracionEntidad ver() {
        return vista(activa());
    }

    /**
     * Guarda los cambios del Administrador. El identificador de acreedor SEPA tiene que llevar el CIF
     * de la entidad, que no cambia aquí.
     */
    @Transactional
    public ConfiguracionEntidad configurar(FormularioConfiguracion formulario) {
        Entidad entidad = activa();
        Configuracion nueva = formulario.configuracion();
        comprobarAcreedor(nueva.acreedorSepa(), entidad.getCif());
        Configuracion antes = entidad.configuracion();
        List<String> cambiados = camposCambiados(antes, nueva);
        if (antes.inicioEjercicioMes() != nueva.inicioEjercicioMes()
                || antes.inicioEjercicioDia() != nueva.inicioEjercicioDia()) {
            eventos.publishEvent(new InicioEjercicioCambiando(entidad.getId()));
        }
        entidad.configurar(nueva);
        entidades.saveAndFlush(entidad);
        if (!cambiados.isEmpty()) {
            auditor.registrar("entidad.configurar", RECURSO, entidad.getId(),
                    Map.of("campos", String.join(",", cambiados)));
        }
        return vista(entidad);
    }

    /** Sube el logotipo nuevo y borra el anterior al confirmar. */
    @Transactional
    public ConfiguracionEntidad subirLogotipo(MultipartFile fichero) {
        Entidad entidad = activa();
        FicheroInfo info;
        try (InputStream contenido = fichero.getInputStream()) {
            info = ficheros.guardar(Logotipo.POLITICA, fichero.getOriginalFilename(), contenido);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer el logotipo subido", e);
        }
        UUID anterior = entidad.asignarLogotipo(info.id());
        entidades.saveAndFlush(entidad);
        if (anterior != null) {
            ficheros.borrar(Logotipo.POLITICA, anterior);
        }
        auditor.registrar("entidad.logotipo", RECURSO, entidad.getId(), Map.of("fichero", info.id()));
        return vista(entidad);
    }

    @Transactional
    public ConfiguracionEntidad quitarLogotipo() {
        Entidad entidad = activa();
        UUID anterior = entidad.asignarLogotipo(null);
        if (anterior != null) {
            entidades.saveAndFlush(entidad);
            ficheros.borrar(Logotipo.POLITICA, anterior);
            auditor.registrar("entidad.quitar_logotipo", RECURSO, entidad.getId(), Map.of("fichero", anterior));
        }
        return vista(entidad);
    }

    /** Logotipo de la entidad activa; {@code 404} si no tiene. */
    @Transactional
    public ContenidoFichero logotipo() {
        UUID ficheroId = activa().getLogoFicheroId();
        if (ficheroId == null) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        return ficheros.abrir(Logotipo.POLITICA, ficheroId);
    }

    @Transactional
    public ConfiguracionEntidad cambiarModulo(ModuloOpcional modulo, boolean activo) {
        Entidad entidad = activa();
        if (modulos.cambiar(modulo, activo)) {
            auditor.registrar("entidad.modulo", RECURSO, entidad.getId(), Map.of("modulo", modulo, "activo", activo));
        }
        return vista(entidad);
    }

    /**
     * Cambia la regla de antigüedad (S16) y avisa al censo, que recalcula la antigüedad de todos sus
     * hermanos en la misma transacción. Queda en la auditoría con la regla anterior.
     */
    @Transactional
    public ConfiguracionEntidad cambiarReglaAntiguedad(ReglaAntiguedad regla) {
        Entidad entidad = activa();
        ReglaAntiguedad anterior = entidad.getReglaAntiguedad();
        if (anterior != regla) {
            entidad.setReglaAntiguedad(regla);
            entidades.saveAndFlush(entidad);
            eventos.publishEvent(new ReglaAntiguedadCambiada(entidad.getId(), regla));
            auditor.registrar("entidad.regla_antiguedad", RECURSO, entidad.getId(),
                    Map.of("antes", anterior, "despues", regla));
        }
        return vista(entidad);
    }

    private Entidad activa() {
        UUID id = ContextoEntidad.entidadActivaObligatoria();
        return entidades.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private ConfiguracionEntidad vista(Entidad entidad) {
        Configuracion c = entidad.configuracion();
        List<ModuloOpcional> activos = modulos.activos();
        List<ConfiguracionEntidad.EstadoModulo> estados = Arrays.stream(ModuloOpcional.values())
                .map(m -> new ConfiguracionEntidad.EstadoModulo(m, activos.contains(m)))
                .toList();
        return new ConfiguracionEntidad(entidad.getTipo(), entidad.getNombre(), entidad.getCif(), c.direccion(),
                c.localidad(), c.provincia(), c.codigoPostal(), c.telefono(), c.emailContacto(), c.emailRespuesta(),
                c.colorPrimario(), c.colorSecundario(), entidad.finalIban(), c.acreedorSepa(), c.inicioEjercicioMes(),
                c.inicioEjercicioDia(), c.nombreSede(), EntidadService.logoUrl(entidad), estados,
                entidad.getReglaAntiguedad());
    }

    private static void comprobarAcreedor(String acreedor, String cif) {
        if (acreedor == null || cif == null) {
            return;
        }
        if (!acreedor.substring(7).equals(cif)) {
            throw ExcepcionNegocio.campoInvalido("acreedorSepa",
                    "El identificador de acreedor SEPA debe llevar el CIF de la entidad.");
        }
    }

    static List<String> camposCambiados(Configuracion antes, Configuracion despues) {
        List<String> campos = new ArrayList<>();
        comparar(campos, "direccion", antes.direccion(), despues.direccion());
        comparar(campos, "localidad", antes.localidad(), despues.localidad());
        comparar(campos, "provincia", antes.provincia(), despues.provincia());
        comparar(campos, "codigoPostal", antes.codigoPostal(), despues.codigoPostal());
        comparar(campos, "telefono", antes.telefono(), despues.telefono());
        comparar(campos, "emailContacto", antes.emailContacto(), despues.emailContacto());
        comparar(campos, "emailRespuesta", antes.emailRespuesta(), despues.emailRespuesta());
        comparar(campos, "colorPrimario", antes.colorPrimario(), despues.colorPrimario());
        comparar(campos, "colorSecundario", antes.colorSecundario(), despues.colorSecundario());
        if (despues.cambiarIban()) {
            campos.add("iban");
        }
        comparar(campos, "acreedorSepa", antes.acreedorSepa(), despues.acreedorSepa());
        comparar(campos, "inicioEjercicio", antes.inicioEjercicioMes() * 100 + antes.inicioEjercicioDia(),
                despues.inicioEjercicioMes() * 100 + despues.inicioEjercicioDia());
        comparar(campos, "nombreSede", antes.nombreSede(), despues.nombreSede());
        return campos;
    }

    private static void comparar(List<String> campos, String nombre, Object antes, Object despues) {
        if (!Objects.equals(antes, despues)) {
            campos.add(nombre);
        }
    }
}

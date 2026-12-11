package es.mananta.comun.auditoria;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.registro.FiltroIdentificadorPeticion;
import tools.jackson.databind.json.JsonMapper;

/**
 * Registro de auditoría (ARQUITECTURA §7). Todo servicio que escribe datos personales o dinero llama a
 * {@link #registrar} dentro de su transacción: si la operación se deshace, su rastro también.
 *
 * <p>Usuario, entidad activa, IP e identificador de petición se toman del contexto, nunca del
 * navegador. El {@code detalle} es para datos técnicos (qué campos cambiaron, cuántos recibos…), nunca
 * valores personales: se rechazan claves como {@code dni}, {@code iban}, {@code nombre} o
 * {@code correo}, y los textos largos.
 *
 * <pre>{@code
 * auditor.registrar("HERMANO_MODIFICADO", "hermano", hermano.getId(), Map.of("campos", "iban,telefono"));
 * }</pre>
 */
@Component
public class Auditor {

    /** Entrada correcta o rechazada por auth-server o por usuario bloqueado. */
    public static final String LOGIN = "LOGIN";
    /** Salida con «Salir». */
    public static final String LOGOUT = "LOGOUT";
    /** Cambio de la entidad activa de la sesión. */
    public static final String CAMBIO_ENTIDAD = "CAMBIO_ENTIDAD";
    /** Intento de leer o escribir datos de otra entidad, bloqueado por el núcleo multientidad. */
    public static final String ACCESO_CRUZADO = "ACCESO_CRUZADO";
    /** Petición rechazada por falta de permiso. */
    public static final String ACCESO_DENEGADO = "ACCESO_DENEGADO";

    private static final Logger LOG = LoggerFactory.getLogger(Auditor.class);

    private static final Pattern ACCION = Pattern.compile("[A-Z][A-Z0-9_]{1,59}");
    private static final Pattern RECURSO = Pattern.compile("[a-z][a-z0-9_]{0,59}");
    private static final Pattern CLAVE_DETALLE = Pattern.compile("[a-z][a-zA-Z0-9]{0,39}");
    private static final int MAXIMO_ENTRADAS = 20;
    private static final int MAXIMO_TEXTO = 200;
    private static final int MAXIMO_ID = 64;

    /** Partes de clave que delatan un dato personal o un secreto. */
    private static final List<String> CLAVES_PROHIBIDAS = List.of(
            "dni", "nif", "iban", "cuenta", "telefono", "movil", "email", "correo", "direccion", "domicilio",
            "nombre", "apellido", "nacimiento", "password", "contrasena", "clave", "token", "secreto", "cookie");

    private final RegistroAuditoria registro;
    private final TransactionTemplate independiente;
    private final JsonMapper json;

    Auditor(RegistroAuditoria registro, PlatformTransactionManager transacciones, JsonMapper json) {
        this.registro = registro;
        this.json = json;
        this.independiente = new TransactionTemplate(transacciones);
        this.independiente.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Registra una acción hecha ({@link ResultadoAuditoria#EXITO}) en la transacción en curso. Si no se
     * puede registrar, la operación falla: no hay acción sensible sin rastro.
     */
    public void registrar(String accion, String recurso, Object recursoId, Map<String, ?> detalle) {
        insertar(new EventoAuditoria(accion, recurso, recursoId, ResultadoAuditoria.EXITO,
                ContextoEntidad.usuario().orElse(null), ContextoEntidad.entidadActiva().orElse(null), detalle));
    }

    /**
     * Registra un intento rechazado ({@link ResultadoAuditoria#DENEGADO}) en su propia transacción, para
     * que quede aunque la operación se deshaga. Nunca lanza: un fallo aquí no cambia la respuesta.
     */
    public void registrarDenegado(String accion, String recurso, Object recursoId, Map<String, ?> detalle) {
        registrarIndependiente(new EventoAuditoria(accion, recurso, recursoId, ResultadoAuditoria.DENEGADO,
                ContextoEntidad.usuario().orElse(null), ContextoEntidad.entidadActiva().orElse(null), detalle));
    }

    /**
     * Registra un evento con usuario y entidad explícitos en su propia transacción (login, salida…).
     * Nunca lanza: si falla, queda en el log de errores.
     */
    public void registrarIndependiente(EventoAuditoria evento) {
        try {
            independiente.executeWithoutResult(estado -> insertar(evento));
        } catch (RuntimeException e) {
            LOG.error("No se pudo registrar la auditoría (accion={}, resultado={})",
                    evento.accion(), evento.resultado(), e);
        }
    }

    private void insertar(EventoAuditoria evento) {
        exigir(evento.accion() != null && ACCION.matcher(evento.accion()).matches(), "acción");
        exigir(evento.recurso() != null && RECURSO.matcher(evento.recurso()).matches(), "recurso");
        exigir(evento.resultado() != null, "resultado");
        String recursoId = evento.recursoId() == null ? null : evento.recursoId().toString();
        exigir(recursoId == null || recursoId.length() <= MAXIMO_ID, "identificador del recurso");
        registro.insertar(evento.usuarioId(), evento.entidadId(), evento.accion(), evento.recurso(), recursoId,
                evento.resultado(), ipDeLaPeticion(), FiltroIdentificadorPeticion.actual().orElse(null),
                detalleJson(evento.detalle()));
    }

    private String detalleJson(Map<String, ?> detalle) {
        if (detalle == null || detalle.isEmpty()) {
            return "{}";
        }
        exigir(detalle.size() <= MAXIMO_ENTRADAS, "detalle (demasiadas entradas)");
        Map<String, Object> limpio = new LinkedHashMap<>();
        detalle.forEach((clave, valor) -> {
            exigir(clave != null && CLAVE_DETALLE.matcher(clave).matches(), "clave del detalle");
            String minusculas = clave.toLowerCase(Locale.ROOT);
            exigir(CLAVES_PROHIBIDAS.stream().noneMatch(minusculas::contains),
                    "clave del detalle «" + clave + "» (parece un dato personal)");
            limpio.put(clave, valorPermitido(clave, valor));
        });
        return json.writeValueAsString(limpio);
    }

    private static Object valorPermitido(String clave, Object valor) {
        return switch (valor) {
            case null -> null;
            case Number numero -> numero;
            case Boolean logico -> logico;
            case UUID uuid -> uuid.toString();
            case Enum<?> enumerado -> enumerado.name();
            case CharSequence texto when texto.length() <= MAXIMO_TEXTO -> texto.toString();
            default -> throw new IllegalArgumentException(
                    "Auditoría: el valor de «" + clave + "» debe ser un número, lógico, UUID, enum o texto corto");
        };
    }

    private static String ipDeLaPeticion() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes atributos) {
            String ip = atributos.getRequest().getRemoteAddr();
            return ip == null || ip.length() > 45 ? null : ip;
        }
        return null;
    }

    private static void exigir(boolean condicion, String que) {
        if (!condicion) {
            throw new IllegalArgumentException("Auditoría: " + que + " no válido");
        }
    }
}

package es.mananta.comun.auditoria;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.web.FiltroPeticion;

/**
 * Registro de auditoría (S06, ARQUITECTURA §7). Toma el usuario y la entidad de {@link ContextoEntidad},
 * la IP de la petición en curso y el identificador de petición de los logs.
 *
 * <p><strong>Obligatorio</strong> en los servicios que escriben datos personales o dinero, y en los
 * accesos a documentos con datos personales. El detalle es para datos técnicos (identificadores,
 * tipos, cantidades): <strong>nunca</strong> nombres, DNI, IBAN, correos, teléfonos ni direcciones.
 *
 * <ul>
 *   <li>{@link #registrar} se une a la transacción en curso: si la operación se deshace, su registro
 *       también (no queda rastro de algo que no pasó).</li>
 *   <li>{@link #registrarDenegado} usa su propia transacción: el intento queda aunque la operación
 *       falle.</li>
 * </ul>
 *
 * Acciones con el formato {@code recurso.verbo} en minúsculas, p. ej. {@code hermano.modificar}.
 */
@Component
public class Auditor {

    private static final Logger LOG = LoggerFactory.getLogger(Auditor.class);

    private static final Pattern CLAVE = Pattern.compile("^[a-z][a-zA-Z0-9_]{0,39}$");
    private static final Pattern ACCION = Pattern.compile("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)*$");
    private static final int LONGITUD_TEXTO = 200;
    private static final int LONGITUD_ID = 100;
    private static final int LONGITUD_IP = 45;

    private final RepositorioAuditoria registros;

    Auditor(RepositorioAuditoria registros) {
        this.registros = registros;
    }

    /** Acción hecha por la persona de la petición en su entidad activa. */
    @Transactional
    public void registrar(String accion, String recurso, Object recursoId, Map<String, ?> detalle) {
        guardar(ContextoEntidad.usuario().orElse(null), ContextoEntidad.entidadActiva().orElse(null), accion, recurso,
                recursoId, ResultadoAuditoria.EXITO, detalle);
    }

    /** Intento impedido (acceso cruzado, sin permiso…). Queda registrado aunque la operación falle. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarDenegado(String accion, String recurso, Object recursoId, Map<String, ?> detalle) {
        guardar(ContextoEntidad.usuario().orElse(null), ContextoEntidad.entidadActiva().orElse(null), accion, recurso,
                recursoId, ResultadoAuditoria.DENEGADO, detalle);
    }

    /**
     * Acción de un usuario y una entidad indicados de forma explícita, para cuando todavía no hay
     * contexto (login) o la entidad es otra que la activa (cambio de entidad). En su propia transacción.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarPara(UUID usuarioId, UUID entidadId, String accion, String recurso, Object recursoId,
            ResultadoAuditoria resultado, Map<String, ?> detalle) {
        guardar(usuarioId, entidadId, accion, recurso, recursoId, resultado, detalle);
    }

    /**
     * Veces que la persona de la petición ha hecho una acción en la última {@code ventana}, en cualquier
     * entidad. Sirve para limitar acciones costosas sin guardar estado en memoria.
     */
    @Transactional(readOnly = true)
    public long contarRecientes(String accion, Duration ventana) {
        UUID usuario = ContextoEntidad.usuario().orElse(null);
        return usuario == null ? 0 : registros.contarDesde(usuario, accion, Instant.now().minus(ventana));
    }

    private void guardar(UUID usuarioId, UUID entidadId, String accion, String recurso, Object recursoId,
            ResultadoAuditoria resultado, Map<String, ?> detalle) {
        Objects.requireNonNull(accion, "accion");
        Objects.requireNonNull(recurso, "recurso");
        Objects.requireNonNull(resultado, "resultado");
        if (!ACCION.matcher(accion).matches() || accion.length() > 60) {
            throw new IllegalArgumentException("Acción de auditoría no válida: " + accion);
        }
        if (recurso.isBlank() || recurso.length() > 60) {
            throw new IllegalArgumentException("Recurso de auditoría no válido");
        }
        String id = recursoId == null ? null : recortar(recursoId.toString(), LONGITUD_ID);
        registros.insertar(usuarioId, entidadId, accion, recurso, id, resultado, ip(), detalle(detalle));
        LOG.debug("Auditoría: {} {} {} ({})", accion, recurso, id, resultado);
    }

    /** Solo valores técnicos simples: texto corto, números, lógicos, UUID y enumerados. */
    static Map<String, Object> detalle(Map<String, ?> detalle) {
        Map<String, Object> limpio = new LinkedHashMap<>();
        if (detalle != null) {
            detalle.forEach((clave, valor) -> {
                if (clave == null || !CLAVE.matcher(clave).matches()) {
                    throw new IllegalArgumentException("Clave de detalle de auditoría no válida: " + clave);
                }
                limpio.put(clave, valorSimple(valor));
            });
        }
        String peticion = MDC.get(FiltroPeticion.MDC_PETICION);
        if (peticion != null) {
            limpio.putIfAbsent("peticion", peticion);
        }
        return Collections.unmodifiableMap(limpio);
    }

    private static Object valorSimple(Object valor) {
        return switch (valor) {
            case null -> null;
            case String texto -> recortar(texto, LONGITUD_TEXTO);
            case Number numero -> numero;
            case Boolean logico -> logico;
            case UUID uuid -> uuid.toString();
            case Enum<?> enumerado -> enumerado.name();
            default -> throw new IllegalArgumentException(
                    "Tipo no admitido en el detalle de auditoría: " + valor.getClass().getSimpleName());
        };
    }

    private static String ip() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes atributos) {
            String ip = atributos.getRequest().getRemoteAddr();
            return ip == null ? null : recortar(ip, LONGITUD_IP);
        }
        return null;
    }

    private static String recortar(String texto, int maximo) {
        return texto.length() <= maximo ? texto : texto.substring(0, maximo);
    }
}

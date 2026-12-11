package es.mananta.comun.registro;

import java.util.List;
import java.util.regex.Pattern;

import org.slf4j.Marker;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;

/**
 * Última barrera para que los logs no lleven credenciales ni datos personales, aunque alguien suba el
 * nivel de log en producción:
 * <ul>
 *   <li>descarta los niveles DEBUG y TRACE de los loggers que vuelcan tráfico HTTP, cabeceras, cuerpos
 *       o los valores de los parámetros SQL (sus avisos y errores sí se escriben);</li>
 *   <li>descarta cualquier línea cuyo mensaje o argumentos de texto contengan una cabecera {@code Cookie},
 *       {@code Set-Cookie} o {@code Authorization}, un token {@code Bearer} o la cookie de sesión.</li>
 * </ul>
 * Lo instala {@link InstaladorFiltroRegistro} al arrancar.
 */
public class FiltroRegistroSensible extends TurboFilter {

    /** Loggers que, a nivel DEBUG o TRACE, escriben cabeceras, cuerpos o parámetros con datos personales. */
    static final List<String> LOGGERS_BLOQUEADOS = List.of(
            "org.springframework.web.filter.CommonsRequestLoggingFilter",
            "org.springframework.web.filter.AbstractRequestLoggingFilter",
            "org.springframework.web.client",
            "org.springframework.http.client",
            "org.apache.hc.client5.http.wire",
            "org.apache.hc.client5.http.headers",
            "org.apache.http.wire",
            "org.apache.http.headers",
            "org.apache.coyote.http11",
            "org.hibernate.orm.jdbc.bind",
            "org.hibernate.type.descriptor.jdbc");

    private static final Pattern SENSIBLE = Pattern.compile(
            "(?i)(\\b(set-)?cookie\\s*[:=]|\\bauthorization\\s*[:=]|\\bbearer\\s+[a-z0-9._~+/-]{8,}|mananta_sesion=)");

    @Override
    public FilterReply decide(Marker marcador, Logger logger, Level nivel, String formato, Object[] argumentos,
            Throwable error) {
        if (logger == null) {
            return FilterReply.NEUTRAL;
        }
        // Lo que no se va a escribir por nivel no se examina (este filtro se llama en cada log).
        if (nivel != null && !nivel.isGreaterOrEqual(logger.getEffectiveLevel())) {
            return FilterReply.NEUTRAL;
        }
        if ((nivel == null || nivel.toInt() < Level.INFO_INT) && bloqueado(logger.getName())) {
            return FilterReply.DENY;
        }
        if (formato != null && contieneSensible(formato, argumentos)) {
            return FilterReply.DENY;
        }
        return FilterReply.NEUTRAL;
    }

    static boolean bloqueado(String nombre) {
        for (String bloqueado : LOGGERS_BLOQUEADOS) {
            if (nombre.equals(bloqueado) || nombre.startsWith(bloqueado + ".")) {
                return true;
            }
        }
        return false;
    }

    private static boolean contieneSensible(String formato, Object[] argumentos) {
        if (SENSIBLE.matcher(formato).find()) {
            return true;
        }
        if (argumentos == null) {
            return false;
        }
        for (Object argumento : argumentos) {
            if (argumento instanceof CharSequence texto && SENSIBLE.matcher(texto).find()) {
                return true;
            }
        }
        return false;
    }
}

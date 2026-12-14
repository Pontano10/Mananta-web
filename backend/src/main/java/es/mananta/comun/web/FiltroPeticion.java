package es.mananta.comun.web;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Primer filtro de cada petición (S06):
 * <ul>
 *   <li>le asigna un identificador ({@code X-Request-Id} del proxy si es válido, o uno nuevo), lo pone
 *       en el MDC ({@value #MDC_PETICION}) para que salga en todos los logs de la petición y lo devuelve
 *       en la respuesta;</li>
 *   <li>al terminar, deja una línea con método, ruta (sin parámetros), estado y duración.</li>
 * </ul>
 * Nunca registra cabeceras (ni {@code Cookie} ni {@code Authorization}), parámetros ni cuerpos: pueden
 * llevar sesiones, tokens o datos personales.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class FiltroPeticion extends OncePerRequestFilter {

    /** Clave del identificador de petición en el MDC y en los logs JSON. */
    public static final String MDC_PETICION = "peticion";

    static final String CABECERA = "X-Request-Id";

    private static final Pattern ID_VALIDO = Pattern.compile("^[A-Za-z0-9-]{8,64}$");
    private static final Logger LOG = LoggerFactory.getLogger("es.mananta.peticiones");

    @Override
    protected void doFilterInternal(HttpServletRequest peticion, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        String recibido = peticion.getHeader(CABECERA);
        String id = recibido != null && ID_VALIDO.matcher(recibido).matches() ? recibido : UUID.randomUUID().toString();
        long inicio = System.nanoTime();
        MDC.put(MDC_PETICION, id);
        respuesta.setHeader(CABECERA, id);
        try {
            cadena.doFilter(peticion, respuesta);
        } finally {
            long milisegundos = (System.nanoTime() - inicio) / 1_000_000;
            if (peticion.getRequestURI().startsWith("/actuator/health")) {
                LOG.debug("{} {} {} {} ms", peticion.getMethod(), peticion.getRequestURI(), respuesta.getStatus(),
                        milisegundos);
            } else {
                LOG.info("{} {} {} {} ms", peticion.getMethod(), peticion.getRequestURI(), respuesta.getStatus(),
                        milisegundos);
            }
            MDC.remove(MDC_PETICION);
        }
    }
}

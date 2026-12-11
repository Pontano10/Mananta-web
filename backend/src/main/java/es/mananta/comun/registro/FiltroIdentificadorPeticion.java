package es.mananta.comun.registro;

import java.io.IOException;
import java.util.Optional;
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
 * Primer filtro de toda petición: le asigna un identificador ({@value #CABECERA}), lo deja en el MDC
 * para que salga en cada línea de log y en la auditoría, y lo devuelve en la respuesta.
 *
 * <p>Registra una línea por petición con método, ruta, estado y duración. Nunca registra la cadena de
 * consulta, cabeceras (tampoco {@code Cookie} ni {@code Authorization}) ni cuerpos: pueden llevar datos
 * personales o credenciales.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class FiltroIdentificadorPeticion extends OncePerRequestFilter {

    /** Cabecera de entrada (de un proxy o balanceador) y de salida con el identificador. */
    public static final String CABECERA = "X-Request-Id";

    /** Clave del MDC con el identificador de la petición. */
    public static final String CLAVE_MDC = "peticion";

    /** Solo se acepta un identificador recibido si es corto y sin caracteres raros (evita inyectar logs). */
    private static final Pattern VALIDO = Pattern.compile("[A-Za-z0-9._-]{8,64}");

    private static final Logger LOG = LoggerFactory.getLogger("es.mananta.peticiones");

    /** Identificador de la petición en curso, si la hay. */
    public static Optional<String> actual() {
        return Optional.ofNullable(MDC.get(CLAVE_MDC));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest peticion, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        String recibido = peticion.getHeader(CABECERA);
        String id = recibido != null && VALIDO.matcher(recibido).matches() ? recibido : UUID.randomUUID().toString();
        long inicio = System.nanoTime();
        MDC.put(CLAVE_MDC, id);
        respuesta.setHeader(CABECERA, id);
        try {
            cadena.doFilter(peticion, respuesta);
        } finally {
            if (!peticion.getRequestURI().startsWith("/actuator/health")) {
                LOG.info("{} {} {} {} ms", peticion.getMethod(), peticion.getRequestURI(), respuesta.getStatus(),
                        (System.nanoTime() - inicio) / 1_000_000);
            }
            MDC.remove(CLAVE_MDC);
        }
    }
}

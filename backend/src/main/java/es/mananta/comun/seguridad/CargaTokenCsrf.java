package es.mananta.comun.seguridad;

import java.io.IOException;

import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Spring Security carga el token CSRF solo cuando alguien lo pide. Este filtro lo pide en cada
 * petición para que la cookie {@code XSRF-TOKEN} exista antes del primer POST de la SPA (p. ej.
 * «Salir» justo después de entrar).
 */
final class CargaTokenCsrf extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest peticion, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        if (peticion.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token) {
            token.getToken();
        }
        cadena.doFilter(peticion, respuesta);
    }
}

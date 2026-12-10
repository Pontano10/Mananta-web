package es.mananta.comun.seguridad;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;

/**
 * Cookie de la sesión del BFF (ADR-0002): {@code MANANTA_SESION}, solo para el servidor
 * ({@code HttpOnly}), solo por HTTPS ({@code Secure}, salvo en desarrollo local), {@code SameSite=Lax}
 * y ruta {@code /}. Es de sesión del navegador: la caducidad la decide el servidor (8 h deslizantes,
 * {@code spring.session.timeout}).
 */
@Configuration
public class SesionConfig {

    public static final String COOKIE_SESION = "MANANTA_SESION";

    @Bean
    CookieSerializer cookieSesion(@Value("${mananta.sesion.cookie-segura:true}") boolean segura) {
        DefaultCookieSerializer cookie = new DefaultCookieSerializer();
        cookie.setCookieName(COOKIE_SESION);
        cookie.setUseHttpOnlyCookie(true);
        cookie.setUseSecureCookie(segura);
        cookie.setSameSite("Lax");
        cookie.setCookiePath("/");
        return cookie;
    }
}

package es.mananta.acceso;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;

import es.mananta.comun.seguridad.AjusteSeguridad;
import es.mananta.comun.seguridad.RutasPublicas;
import es.mananta.comun.seguridad.SesionConfig;
import es.mananta.comun.auditoria.Auditor;
import tools.jackson.databind.json.JsonMapper;

/**
 * Login con auth-server mediante el BFF (S04, ADR-0002):
 * <ul>
 *   <li>{@code GET /oauth2/authorization/auth} inicia el login (código + PKCE);</li>
 *   <li>{@code /login/oauth2/code/auth} recibe el código, valida el ID token y crea la sesión;</li>
 *   <li>{@code POST /api/salir} cierra la sesión local y devuelve la dirección de cierre en auth-server;</li>
 *   <li>{@code POST /api/integracion/auth/backchannel-logout} recibe los cierres de auth-server;</li>
 *   <li>{@code POST /api/integracion/auth/eventos} recibe los eventos de usuario de auth-server (S09).</li>
 * </ul>
 * Los tokens se guardan solo en la sesión del servidor (PostgreSQL); el navegador solo tiene la cookie.
 */
@Configuration
@EnableConfigurationProperties(PropiedadesAuth.class)
class LoginConfig {

    static final String RUTA_SALIR = "/api/salir";
    static final String RUTA_BACKCHANNEL = "/api/integracion/auth/backchannel-logout";
    /**
     * Rutas que se usan sin sesión ni CSRF: las de los endpoints marcados {@code @SinSesion}. Una prueba
     * comprueba que esta lista y las anotaciones coinciden (S14).
     */
    static final String[] RUTAS_SIN_SESION = {RUTA_BACKCHANNEL, EventosAuthController.RUTA,
            RutasPublicas.ENLACE_CONSULTAR, RutasPublicas.ENLACE_DESCARGAR};

    @Bean
    @Order(0)
    AjusteSeguridad loginAuthServer(RegistroAuthServer registro, UsuarioOidcService usuarios, JsonMapper json,
            UsuarioService personas, Auditor auditor) {
        return http -> {
            DefaultOAuth2AuthorizationRequestResolver resolutor = new DefaultOAuth2AuthorizationRequestResolver(
                    registro, OAuth2AuthorizationRequestRedirectFilter.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI);

            http.oauth2Login(login -> login
                    // Sin página de login generada: la SPA ofrece «Iniciar sesión».
                    .loginPage("/")
                    .clientRegistrationRepository(registro)
                    .authorizationEndpoint(autorizacion -> autorizacion.authorizationRequestResolver(resolutor))
                    // Tokens en la sesión (PostgreSQL), no en memoria: cualquier instancia atiende.
                    .authorizedClientRepository(new HttpSessionOAuth2AuthorizedClientRepository())
                    .userInfoEndpoint(userInfo -> userInfo.oidcUserService(usuarios))
                    .defaultSuccessUrl("/", true)
                    .failureUrl("/error"));

            http.logout(salir -> salir
                    .logoutUrl(RUTA_SALIR)
                    .invalidateHttpSession(true)
                    .clearAuthentication(true)
                    .deleteCookies(SesionConfig.COOKIE_SESION)
                    .addLogoutHandler(new AuditoriaSalida(personas, auditor))
                    .logoutSuccessHandler(new SalidaHandler(registro, json)));

            // Avisos servidor a servidor de auth-server (los autentica su firma) y enlaces seguros de los
            // envíos (S26, los autentica el token del enlace): sin sesión ni CSRF.
            http.csrf(csrf -> csrf.ignoringRequestMatchers(RUTAS_SIN_SESION));
            http.authorizeHttpRequests(peticiones -> peticiones.requestMatchers(RUTAS_SIN_SESION).permitAll());
        };
    }
}

package es.mananta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.net.URI;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponentsBuilder;

import es.mananta.ServidorOidcSimulado.Persona;
import jakarta.servlet.http.Cookie;

/**
 * Un navegador de prueba sobre MockMvc: guarda las cookies que fija el backend y las envía en las
 * peticiones siguientes, y sabe recorrer el login con el auth-server simulado.
 */
public final class Navegador {

    public static final String COOKIE_SESION = "MANANTA_SESION";

    private final MockMvc mvc;
    private final ServidorOidcSimulado auth;
    private final Map<String, String> cookies = new HashMap<>();
    /** Cabeceras {@code Set-Cookie} de la última respuesta. */
    private String[] ultimasCookies = new String[0];

    public Navegador(MockMvc mvc, ServidorOidcSimulado auth) {
        this.mvc = mvc;
        this.auth = auth;
    }

    public MvcResult hacer(AbstractMockHttpServletRequestBuilder<?> peticion) throws Exception {
        cookies.forEach((nombre, valor) -> peticion.cookie(new Cookie(nombre, valor)));
        MvcResult resultado = mvc.perform((RequestBuilder) peticion).andReturn();
        guardarCookies(resultado.getResponse());
        return resultado;
    }

    /** Recorre el login completo y devuelve la respuesta del callback. */
    public MvcResult entrar(Persona persona) throws Exception {
        return completar(iniciar(), persona);
    }

    /** Primer paso: pide el login al BFF y devuelve los parámetros con los que redirige a auth-server. */
    public Map<String, String> iniciar() throws Exception {
        MvcResult inicio = hacer(get("/oauth2/authorization/auth"));
        assertThat(inicio.getResponse().getStatus()).isEqualTo(302);
        String destino = inicio.getResponse().getRedirectedUrl();
        assertThat(destino).startsWith(auth.emisor() + "/authorize");
        Map<String, String> parametros = new HashMap<>();
        UriComponentsBuilder.fromUri(URI.create(destino)).build().getQueryParams().toSingleValueMap()
                .forEach((clave, valor) -> parametros.put(clave, decodificar(valor)));
        assertThat(parametros).containsEntry("response_type", "code")
                .containsEntry("client_id", ServidorOidcSimulado.CLIENTE)
                .containsEntry("code_challenge_method", "S256")
                .containsKeys("state", "nonce", "code_challenge");
        assertThat(parametros.get("scope")).contains("openid", "profile", "email", "offline_access");
        return parametros;
    }

    /** Segundo paso: la persona entra en auth-server y vuelve al callback con el código. */
    public MvcResult completar(Map<String, String> parametros, Persona persona) throws Exception {
        String codigo = auth.autorizar(persona, parametros.get("nonce"), parametros.get("code_challenge"));
        return hacer(get("/login/oauth2/code/auth").param("code", codigo).param("state", parametros.get("state")));
    }

    /**
     * Hace una petición con el token CSRF, como Angular (cabecera {@code X-XSRF-TOKEN}). Si todavía no
     * hay cookie {@code XSRF-TOKEN}, la pide antes con {@code GET /api/yo}.
     */
    public MvcResult hacerConCsrf(AbstractMockHttpServletRequestBuilder<?> peticion) throws Exception {
        if (cookie("XSRF-TOKEN") == null) {
            hacer(get("/api/yo"));
        }
        return hacer(peticion.header("X-XSRF-TOKEN", cookie("XSRF-TOKEN")));
    }

    public String cookie(String nombre) {
        return cookies.get(nombre);
    }

    public void olvidarCookie(String nombre) {
        cookies.remove(nombre);
    }

    public String[] ultimasCookies() {
        return ultimasCookies;
    }

    private void guardarCookies(MockHttpServletResponse respuesta) {
        ultimasCookies = respuesta.getHeaders("Set-Cookie").toArray(String[]::new);
        Arrays.stream(ultimasCookies).forEach(cabecera -> {
            String par = cabecera.split(";", 2)[0];
            int igual = par.indexOf('=');
            String nombre = par.substring(0, igual).trim();
            String valor = par.substring(igual + 1).trim();
            boolean borrada = valor.isEmpty() || cabecera.toLowerCase().contains("max-age=0");
            if (borrada) {
                cookies.remove(nombre);
            } else {
                cookies.put(nombre, valor);
            }
        });
    }

    private static String decodificar(String valor) {
        return java.net.URLDecoder.decode(valor, java.nio.charset.StandardCharsets.UTF_8);
    }
}

package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.UriComponentsBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaIntegracion;
import es.mananta.ServidorOidcSimulado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Login con auth-server mediante el BFF (S04): sesión, cookie, {@code /api/yo}, CSRF y salida. */
class LoginIT extends PruebaIntegracion {

    @Autowired
    JdbcTemplate jdbc;

    Navegador navegador;

    @BeforeEach
    void nuevoNavegador() {
        navegador = new Navegador(mvc, AUTH);
    }

    @Test
    void elLoginCompletoCreaElUsuarioYAbreLaSesion() throws Exception {
        Persona ana = Persona.nueva("Ana Ruiz", "hermano");

        MvcResult callback = navegador.entrar(ana);

        assertThat(callback.getResponse().getStatus()).isEqualTo(302);
        assertThat(callback.getResponse().getRedirectedUrl()).isEqualTo("/");
        Map<String, Object> fila = jdbc.queryForMap("SELECT * FROM usuario WHERE sub = ?", ana.sub());
        assertThat(fila).containsEntry("email", ana.email()).containsEntry("nombre", "Ana Ruiz")
                .containsEntry("estado", "ACTIVO");

        MvcResult yo = navegador.hacer(get("/api/yo"));
        assertThat(yo.getResponse().getStatus()).isEqualTo(200);
        String cuerpo = yo.getResponse().getContentAsString();
        assertThat((String) JsonPath.read(cuerpo, "$.usuario.id")).isEqualTo(fila.get("id").toString());
        assertThat((String) JsonPath.read(cuerpo, "$.usuario.nombre")).isEqualTo("Ana Ruiz");
        assertThat((String) JsonPath.read(cuerpo, "$.usuario.correo")).isEqualTo(ana.email());
        assertThat((Boolean) JsonPath.read(cuerpo, "$.superAdmin")).isFalse();
        assertThat((Object) JsonPath.read(cuerpo, "$.entidadActiva")).isNull();
        assertThat(yo.getResponse().getHeader("Cache-Control")).contains("no-store");
    }

    @Test
    void ningunTokenLlegaAlNavegador() throws Exception {
        MvcResult callback = navegador.entrar(Persona.nueva("Luis", "hermano"));
        MvcResult yo = navegador.hacer(get("/api/yo"));

        assertThat(AUTH.tokensEmitidos()).hasSize(3);
        for (String token : AUTH.tokensEmitidos()) {
            assertThat(yo.getResponse().getContentAsString()).doesNotContain(token);
            assertThat(String.join("\n", callback.getResponse().getHeaderNames().stream()
                    .flatMap(n -> callback.getResponse().getHeaders(n).stream()).toList())).doesNotContain(token);
        }
        assertThat(callback.getResponse().getContentAsString()).isEmpty();
    }

    @Test
    void unSubDesconocidoSeDaDeAltaYLosSiguientesLoginsActualizanSinDuplicar() throws Exception {
        Persona eva = Persona.nueva("Eva", "hermano");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM usuario WHERE sub = ?", Integer.class, eva.sub()))
                .isZero();

        navegador.entrar(eva);
        new Navegador(mvc, AUTH).entrar(eva.conNombre("Eva María").conOtraSesion());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM usuario WHERE sub = ?", Integer.class, eva.sub()))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT nombre FROM usuario WHERE sub = ?", String.class, eva.sub()))
                .isEqualTo("Eva María");
    }

    @Test
    void elRolSuperadminDeAuthServerHaceSuperAdmin() throws Exception {
        navegador.entrar(Persona.nueva("Sara", "superadmin", "hermano"));

        String cuerpo = navegador.hacer(get("/api/yo")).getResponse().getContentAsString();

        assertThat((Boolean) JsonPath.read(cuerpo, "$.superAdmin")).isTrue();
    }

    @Test
    void elIdentificadorDeSesionCambiaAlEntrar() throws Exception {
        Map<String, String> parametros = navegador.iniciar();
        String previa = navegador.cookie(Navegador.COOKIE_SESION);
        assertThat(previa).isNotNull();

        navegador.completar(parametros, Persona.nueva("Rosa", "hermano"));

        assertThat(navegador.cookie(Navegador.COOKIE_SESION)).isNotNull().isNotEqualTo(previa);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM spring_session WHERE session_id = ?", Integer.class,
                decodificarSesion(previa))).isZero();
    }

    @Test
    void laCookieDeSesionEsHttpOnlySecureYSameSiteLax() throws Exception {
        navegador.entrar(Persona.nueva("Marta", "hermano"));

        String cabecera = java.util.Arrays.stream(navegador.ultimasCookies())
                .filter(c -> c.startsWith(Navegador.COOKIE_SESION + "="))
                .findFirst().orElseThrow();
        assertThat(cabecera).contains("HttpOnly").contains("Secure").contains("SameSite=Lax").contains("Path=/");
        assertThat(cabecera).doesNotContain("Max-Age").doesNotContain("Expires");
    }

    @Test
    void laSesionDuraOchoHorasDesdeLaUltimaPeticion() throws Exception {
        navegador.entrar(Persona.nueva("Inés", "hermano"));

        Integer segundos = jdbc.queryForObject(
                "SELECT max_inactive_interval FROM spring_session WHERE session_id = ?", Integer.class,
                decodificarSesion(navegador.cookie(Navegador.COOKIE_SESION)));

        assertThat(segundos).isEqualTo(8 * 60 * 60);
    }

    @Test
    void laCookieCsrfLaPuedeLeerAngularYEsSameSiteLax() throws Exception {
        // Con Servlet 6 Spring Security añade la cookie como objeto (SameSite va en sus atributos).
        jakarta.servlet.http.Cookie cookie = navegador.hacer(get("/api/yo")).getResponse().getCookie("XSRF-TOKEN");

        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).isFalse();
        assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
        assertThat(cookie.getPath()).isEqualTo("/");
    }

    @Test
    void sinSesionApiYoResponde401() throws Exception {
        MvcResult yo = navegador.hacer(get("/api/yo"));

        assertThat(yo.getResponse().getStatus()).isEqualTo(401);
        assertThat((String) JsonPath.read(yo.getResponse().getContentAsString(), "$.error")).isEqualTo("no_autenticado");
    }

    @Test
    void unaSesionCaducadaResponde401() throws Exception {
        navegador.entrar(Persona.nueva("Juan", "hermano"));
        assertThat(navegador.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(200);

        jdbc.update("UPDATE spring_session SET last_access_time = 0, expiry_time = 0 WHERE session_id = ?",
                decodificarSesion(navegador.cookie(Navegador.COOKIE_SESION)));

        assertThat(navegador.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void unUsuarioBloqueadoPierdeLaSesionYNoPuedeEntrar() throws Exception {
        Persona bea = Persona.nueva("Bea", "hermano");
        navegador.entrar(bea);
        jdbc.update("UPDATE usuario SET estado = 'BLOQUEADO' WHERE sub = ?", bea.sub());

        assertThat(navegador.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(401);
        assertThat(navegador.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(401);

        MvcResult otraVez = new Navegador(mvc, AUTH).entrar(bea.conOtraSesion());
        assertThat(otraVez.getResponse().getRedirectedUrl()).isEqualTo("/error");
    }

    @Test
    void salirSinTokenCsrfResponde403YNoCierraLaSesion() throws Exception {
        navegador.entrar(Persona.nueva("Carmen", "hermano"));

        MvcResult salir = navegador.hacer(post("/api/salir"));

        assertThat(salir.getResponse().getStatus()).isEqualTo(403);
        assertThat((String) JsonPath.read(salir.getResponse().getContentAsString(), "$.error"))
                .isEqualTo("csrf_invalido");
        assertThat(navegador.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void salirConTokenCsrfCierraLaSesionYDevuelveElCierreEnAuthServer() throws Exception {
        Persona pilar = Persona.nueva("Pilar", "hermano");
        navegador.entrar(pilar);
        navegador.hacer(get("/api/yo"));
        String csrf = navegador.cookie("XSRF-TOKEN");
        assertThat(csrf).as("la cookie XSRF-TOKEN llega sin pedirla").isNotBlank();
        String sesion = decodificarSesion(navegador.cookie(Navegador.COOKIE_SESION));

        MvcResult salir = navegador.hacer(post("/api/salir").header("X-XSRF-TOKEN", csrf));

        assertThat(salir.getResponse().getStatus()).isEqualTo(200);
        String url = JsonPath.read(salir.getResponse().getContentAsString(), "$.url");
        assertThat(url).startsWith(AUTH.emisor() + "/logout?");
        Map<String, String> parametros = UriComponentsBuilder.fromUriString(url).build().getQueryParams()
                .toSingleValueMap();
        assertThat(parametros).containsEntry("client_id", ServidorOidcSimulado.CLIENTE)
                .containsKey("id_token_hint");
        assertThat(java.net.URLDecoder.decode(parametros.get("post_logout_redirect_uri"),
                java.nio.charset.StandardCharsets.UTF_8)).isEqualTo("http://localhost/");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM spring_session WHERE session_id = ?", Integer.class,
                sesion)).isZero();
        assertThat(navegador.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void salirSinSesionLlevaAlInicio() throws Exception {
        navegador.hacer(get("/api/yo"));
        String csrf = navegador.cookie("XSRF-TOKEN");

        MvcResult salir = navegador.hacer(post("/api/salir").header("X-XSRF-TOKEN", csrf));

        assertThat(salir.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(salir.getResponse().getContentAsString(), "$.url"))
                .isEqualTo("http://localhost/");
    }

    /** La cookie de Spring Session lleva el identificador en Base64. */
    static String decodificarSesion(String cookie) {
        return new String(java.util.Base64.getDecoder().decode(cookie), java.nio.charset.StandardCharsets.UTF_8);
    }
}

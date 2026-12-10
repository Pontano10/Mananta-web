package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.Date;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaIntegracion;
import es.mananta.ServidorOidcSimulado;
import es.mananta.ServidorOidcSimulado.Persona;

/**
 * Back-Channel Logout (S04): auth-server avisa de que una sesión se cerró y Mananta cierra la suya.
 * Un token inválido por cualquier motivo se rechaza con 400 y no cierra nada.
 */
class BackchannelLogoutIT extends PruebaIntegracion {

    private static final String RUTA = "/api/integracion/auth/backchannel-logout";

    @Test
    void unLogoutTokenValidoCierraSoloLaSesionDeEseSid() throws Exception {
        Persona ana = Persona.nueva("Ana", "hermano");
        Navegador movil = conSesion(ana);
        Persona anaEnElOrdenador = ana.conOtraSesion();
        Navegador ordenador = conSesion(anaEnElOrdenador);

        MvcResult respuesta = enviar(AUTH.logoutToken(ana));

        assertThat(respuesta.getResponse().getStatus()).isEqualTo(200);
        assertThat(respuesta.getResponse().getHeader("Cache-Control")).contains("no-store");
        assertThat(movil.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(401);
        assertThat(ordenador.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void sinSidCierraTodasLasSesionesDeLaPersona() throws Exception {
        Persona luis = Persona.nueva("Luis", "hermano");
        Navegador uno = conSesion(luis);
        Navegador dos = conSesion(luis.conOtraSesion());
        Navegador otraPersona = conSesion(Persona.nueva("Otro", "hermano"));

        MvcResult respuesta = enviar(AUTH.logoutToken(luis, claims -> claims.claim("sid", null)));

        assertThat(respuesta.getResponse().getStatus()).isEqualTo(200);
        assertThat(uno.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(401);
        assertThat(dos.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(401);
        assertThat(otraPersona.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void unaSesionYaCerradaSigueSiendoUnExito() throws Exception {
        assertThat(enviar(AUTH.logoutToken(Persona.nueva("Nadie", "hermano"))).getResponse().getStatus())
                .isEqualTo(200);
    }

    @Test
    void unJtiRepetidoSeRechaza() throws Exception {
        Persona eva = Persona.nueva("Eva", "hermano");
        String token = AUTH.logoutToken(eva);
        assertThat(enviar(token).getResponse().getStatus()).isEqualTo(200);

        Navegador nueva = conSesion(eva);
        MvcResult repetido = enviar(token);

        assertThat(repetido.getResponse().getStatus()).isEqualTo(400);
        assertThat((String) JsonPath.read(repetido.getResponse().getContentAsString(), "$.error"))
                .isEqualTo("peticion_invalida");
        assertThat(nueva.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void unaFirmaDeOtraClaveSeRechazaSinCerrarNada() throws Exception {
        Persona pepe = Persona.nueva("Pepe", "hermano");
        Navegador sesion = conSesion(pepe);

        String falso = AUTH.logoutToken(pepe, claims -> { }, ServidorOidcSimulado.otraClave(), "logout+jwt");

        assertThat(enviar(falso).getResponse().getStatus()).isEqualTo(400);
        assertThat(sesion.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void otraAudienciaOtroEmisorOSinEventoSeRechazan() throws Exception {
        Persona rosa = Persona.nueva("Rosa", "hermano");
        Navegador sesion = conSesion(rosa);

        assertThat(rechazado(AUTH.logoutToken(rosa, c -> c.audience("otra-aplicacion")))).isTrue();
        assertThat(rechazado(AUTH.logoutToken(rosa, c -> c.issuer("http://127.0.0.1:1/otro")))).isTrue();
        assertThat(rechazado(AUTH.logoutToken(rosa, c -> c.claim("events", Map.of("otro", Map.of()))))).isTrue();
        assertThat(rechazado(AUTH.logoutToken(rosa, c -> c.claim("events", null)))).isTrue();
        assertThat(rechazado(AUTH.logoutToken(rosa, c -> c.claim("nonce", "abc")))).isTrue();
        assertThat(rechazado(AUTH.logoutToken(rosa, c -> c.jwtID(null)))).isTrue();
        assertThat(rechazado(AUTH.logoutToken(rosa, c -> c.subject(null)))).isTrue();
        assertThat(rechazado(AUTH.logoutToken(rosa, c -> c.issueTime(null)))).isTrue();
        assertThat(rechazado(AUTH.logoutToken(rosa, c -> c.expirationTime(new Date(System.currentTimeMillis() - 300_000)))))
                .isTrue();

        assertThat(sesion.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void unIdTokenNoSirveComoLogoutToken() throws Exception {
        Persona pilar = Persona.nueva("Pilar", "hermano");
        Navegador sesion = conSesion(pilar);

        assertThat(rechazado(AUTH.logoutToken(pilar, c -> { }, null, "JWT"))).isTrue();
        assertThat(sesion.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void sinTokenOConBasuraSeRechaza() throws Exception {
        assertThat(mvc.perform(post(RUTA).contentType(MediaType.APPLICATION_FORM_URLENCODED))
                .andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(rechazado("no-es-un-jwt")).isTrue();
    }

    private Navegador conSesion(Persona persona) throws Exception {
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(persona);
        assertThat(navegador.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(200);
        return navegador;
    }

    private boolean rechazado(String token) throws Exception {
        return enviar(token).getResponse().getStatus() == 400;
    }

    /** Como auth-server: POST de formulario, sin cookies ni token CSRF. */
    private MvcResult enviar(String token) throws Exception {
        return mvc.perform(post(RUTA)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("logout_token", token))
                .andReturn();
    }
}

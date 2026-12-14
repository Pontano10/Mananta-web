package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import es.mananta.DatosPrueba;
import es.mananta.Navegador;
import es.mananta.PruebaIntegracion;
import es.mananta.ServidorOidcSimulado.Persona;

/**
 * Webhook de eventos de usuario de auth-server (S09): firma, idempotencia por {@code id}, orden por
 * {@code timeMs} y efectos de bloqueo, borrado y cambio de correo.
 */
class EventosAuthIT extends PruebaIntegracion {

    private static final String RUTA = "/api/integracion/auth/eventos";
    private static final AtomicLong RELOJ = new AtomicLong(1_790_000_000_000L);

    @Autowired
    JdbcTemplate jdbc;

    DatosPrueba datos;

    @BeforeEach
    void preparar() {
        AUTH.olvidarFallos();
        datos = new DatosPrueba(jdbc);
    }

    @AfterEach
    void limpiar() {
        AUTH.olvidarFallos();
    }

    // --- Firma -----------------------------------------------------------------------------------------

    @Test
    void sinFirmaOConFirmaNoValidaResponde401YNoCambiaNada() throws Exception {
        Persona ana = conSesionEnUnaEntidad("Ana");
        String cuerpo = evento(UUID.randomUUID().toString(), "user.blocked", ana.sub(), instante(), "app");
        long ahora = Instant.now().getEpochSecond();

        assertThat(enviar(cuerpo, null).getResponse().getStatus()).isEqualTo(401);
        assertThat(enviar(cuerpo, firma(cuerpo, "whsec_otro", ahora)).getResponse().getStatus()).isEqualTo(401);
        assertThat(enviar(cuerpo, firma(cuerpo, SECRETO_WEBHOOK, ahora - 600)).getResponse().getStatus())
                .as("fuera de la ventana de 5 minutos").isEqualTo(401);
        assertThat(enviar(cuerpo, "t=" + ahora + ",v1=no-es-hex").getResponse().getStatus()).isEqualTo(401);
        String alterado = cuerpo.replace("user.blocked", "user.deleted");
        assertThat(enviar(alterado, firma(cuerpo, SECRETO_WEBHOOK, ahora)).getResponse().getStatus())
                .as("firma de otro cuerpo").isEqualTo(401);

        assertThat(estadoUsuario(ana)).isEqualTo("ACTIVO");
    }

    @Test
    void enUnaRotacionBastaConQueCoincidaUnaDeLasDosFirmas() throws Exception {
        Persona luis = conSesionEnUnaEntidad("Luis");
        String cuerpo = evento(UUID.randomUUID().toString(), "user.blocked", luis.sub(), instante(), "account");
        long ahora = Instant.now().getEpochSecond();
        String otra = firma(cuerpo, "whsec_anterior", ahora).replaceFirst("^t=\\d+,", "");
        String cabecera = firma(cuerpo, SECRETO_WEBHOOK, ahora) + "," + otra;

        assertThat(enviar(cuerpo, cabecera).getResponse().getStatus()).isEqualTo(204);
        assertThat(estadoUsuario(luis)).isEqualTo("BLOQUEADO");
    }

    // --- Efectos ---------------------------------------------------------------------------------------

    @Test
    void unBloqueoCierraLasSesionesYUnDesbloqueoDelMismoAmbitoLasDejaEntrarDeNuevo() throws Exception {
        Persona marta = Persona.nueva("Marta", "hermano");
        UUID entidad = datos.corporacion("Corporación de Marta");
        datos.usuarioEn(marta, entidad);
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(marta);

        assertThat(firmarYEnviar(evento(UUID.randomUUID().toString(), "user.blocked", marta.sub(), instante(), "app"))
                .getResponse().getStatus()).isEqualTo(204);

        assertThat(estadoUsuario(marta)).isEqualTo("BLOQUEADO");
        assertThat(navegador.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(401);

        firmarYEnviar(evento(UUID.randomUUID().toString(), "user.unblocked", marta.sub(), instante(), "app"));

        assertThat(estadoUsuario(marta)).isEqualTo("ACTIVO");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM membresia m JOIN usuario u ON u.id = m.usuario_id
                 WHERE u.sub = ? AND m.estado = 'ACTIVA'
                """, Integer.class, marta.sub())).as("las membresías no se tocan").isEqualTo(1);
        Navegador otraVez = new Navegador(mvc, AUTH);
        otraVez.entrar(marta);
        assertThat(otraVez.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void unDesbloqueoDeLaAplicacionNoLevantaUnBloqueoDeLaCuenta() throws Exception {
        Persona pedro = conSesionEnUnaEntidad("Pedro");

        firmarYEnviar(evento(UUID.randomUUID().toString(), "user.blocked", pedro.sub(), instante(), "account"));
        firmarYEnviar(evento(UUID.randomUUID().toString(), "user.unblocked", pedro.sub(), instante(), "app"));

        assertThat(estadoUsuario(pedro)).isEqualTo("BLOQUEADO");
    }

    @Test
    void unEventoRepetidoNoTieneEfecto() throws Exception {
        Persona eva = conSesionEnUnaEntidad("Eva");
        String bloqueo = evento(UUID.randomUUID().toString(), "user.blocked", eva.sub(), instante(), "app");
        firmarYEnviar(bloqueo);
        firmarYEnviar(evento(UUID.randomUUID().toString(), "user.unblocked", eva.sub(), instante(), "app"));

        MvcResult repetido = firmarYEnviar(bloqueo);

        assertThat(repetido.getResponse().getStatus()).isEqualTo(204);
        assertThat(estadoUsuario(eva)).isEqualTo("ACTIVO");
    }

    @Test
    void siLleganDesordenadosSeQuedaElMasReciente() throws Exception {
        Persona juan = conSesionEnUnaEntidad("Juan");
        long antes = instante();
        long despues = instante();

        firmarYEnviar(evento(UUID.randomUUID().toString(), "user.unblocked", juan.sub(), despues, "app"));
        firmarYEnviar(evento(UUID.randomUUID().toString(), "user.blocked", juan.sub(), antes, "app"));

        assertThat(estadoUsuario(juan)).as("el bloqueo antiguo llega tarde y no se aplica").isEqualTo("ACTIVO");
    }

    @Test
    void unaCuentaBorradaPierdeSusDatosYSusMembresias() throws Exception {
        Persona rosa = conSesionEnUnaEntidad("Rosa");

        firmarYEnviar(evento(UUID.randomUUID().toString(), "user.deleted", rosa.sub(), instante(), null));

        assertThat(estadoUsuario(rosa)).isEqualTo("BLOQUEADO");
        assertThat(jdbc.queryForObject("SELECT email FROM usuario WHERE sub = ?", String.class, rosa.sub())).isNull();
        assertThat(jdbc.queryForObject("SELECT nombre FROM usuario WHERE sub = ?", String.class, rosa.sub())).isNull();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM membresia m JOIN usuario u ON u.id = m.usuario_id
                 WHERE u.sub = ? AND m.estado = 'ACTIVA'
                """, Integer.class, rosa.sub())).isZero();
    }

    @Test
    void unCambioDeCorreoSeConsultaEnLaApiDeMaquina() throws Exception {
        Persona carmen = conSesionEnUnaEntidad("Carmen");
        AUTH.correoActual(carmen, "carmen.nueva@example.test");

        MvcResult respuesta = firmarYEnviar(
                evento(UUID.randomUUID().toString(), "user.email_changed", carmen.sub(), instante(), null));

        assertThat(respuesta.getResponse().getStatus()).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT email FROM usuario WHERE sub = ?", String.class, carmen.sub()))
                .isEqualTo("carmen.nueva@example.test");
    }

    @Test
    void siAuthServerNoRespondeAlConsultarElCorreoDa503YElReintentoFunciona() throws Exception {
        Persona olga = conSesionEnUnaEntidad("Olga");
        AUTH.correoActual(olga, "olga.nueva@example.test");
        AUTH.fallarProxima(503, "unavailable", null);
        String cuerpo = evento(UUID.randomUUID().toString(), "user.email_changed", olga.sub(), instante(), null);

        assertThat(firmarYEnviar(cuerpo).getResponse().getStatus()).isEqualTo(503);
        assertThat(firmarYEnviar(cuerpo).getResponse().getStatus()).as("reintento de auth-server").isEqualTo(204);

        assertThat(jdbc.queryForObject("SELECT email FROM usuario WHERE sub = ?", String.class, olga.sub()))
                .isEqualTo("olga.nueva@example.test");
    }

    @Test
    void unTipoDesconocidoODeUnaPersonaQueNoConocemosSeAceptaSinEfecto() throws Exception {
        assertThat(firmarYEnviar(evento(UUID.randomUUID().toString(), "user.email_verified",
                UUID.randomUUID().toString(), instante(), null)).getResponse().getStatus()).isEqualTo(204);
        assertThat(firmarYEnviar(evento(UUID.randomUUID().toString(), "user.blocked",
                UUID.randomUUID().toString(), instante(), "app")).getResponse().getStatus()).isEqualTo(204);
    }

    @Test
    void unCuerpoFirmadoPeroSinIdDa400() throws Exception {
        String cuerpo = "{\"type\":\"user.blocked\",\"timeMs\":1}";

        assertThat(firmarYEnviar(cuerpo).getResponse().getStatus()).isEqualTo(400);
    }

    // --- Ayudas ----------------------------------------------------------------------------------------

    private Persona conSesionEnUnaEntidad(String nombre) throws Exception {
        Persona persona = Persona.nueva(nombre, "hermano");
        datos.usuarioEn(persona, datos.corporacion("Corporación de " + nombre));
        new Navegador(mvc, AUTH).entrar(persona);
        return persona;
    }

    private static long instante() {
        return RELOJ.addAndGet(1000);
    }

    private static String evento(String id, String tipo, String sub, long timeMs, String ambito) {
        String scope = ambito == null ? "" : ",\"scope\":\"" + ambito + "\"";
        return "{\"id\":\"%s\",\"type\":\"%s\",\"time\":%d,\"sub\":\"%s\",\"app\":\"MANANTA\",\"timeMs\":%d%s}"
                .formatted(id, tipo, timeMs / 1000, sub, timeMs, scope);
    }

    private MvcResult firmarYEnviar(String cuerpo) throws Exception {
        return enviar(cuerpo, firma(cuerpo, SECRETO_WEBHOOK, Instant.now().getEpochSecond()));
    }

    private MvcResult enviar(String cuerpo, String firma) throws Exception {
        var peticion = post(RUTA).contentType(MediaType.APPLICATION_JSON).content(cuerpo);
        if (firma != null) {
            peticion.header("X-Auth-Signature", firma);
        }
        return mvc.perform(peticion).andReturn();
    }

    private static String firma(String cuerpo, String secreto, long t) {
        byte[] hmac = FirmaEventosAuth.firmar(secreto, t, cuerpo.getBytes(StandardCharsets.UTF_8));
        return "t=" + t + ",v1=" + HexFormat.of().formatHex(hmac);
    }

    private String estadoUsuario(Persona persona) {
        return jdbc.queryForObject("SELECT estado FROM usuario WHERE sub = ?", String.class, persona.sub());
    }
}

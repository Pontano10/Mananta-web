package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import es.mananta.DatosPrueba;
import es.mananta.Navegador;
import es.mananta.PruebaIntegracion;
import es.mananta.ServidorOidcSimulado.Persona;

/** Entidad activa de la sesión: elección, cambio, membresías y entidades suspendidas (S05). */
class EntidadActivaIT extends PruebaIntegracion {

    private static final String NOTAS = "/api/pruebas/notas";

    @Autowired
    JdbcTemplate jdbc;

    DatosPrueba datos;
    UUID corporacion;
    UUID cofradia;
    Navegador navegador;

    @BeforeEach
    void preparar() {
        datos = new DatosPrueba(jdbc);
        corporacion = datos.corporacion("Corporación de prueba");
        cofradia = datos.cofradia("Cofradía de prueba");
        navegador = new Navegador(mvc, AUTH);
    }

    @Test
    void conUnaSolaEntidadSeActivaSola() throws Exception {
        Persona ana = Persona.nueva("Ana", "hermano");
        datos.usuarioEn(ana, corporacion);
        navegador.entrar(ana);

        String yo = yo();

        assertThat((String) JsonPath.read(yo, "$.entidadActiva.id")).isEqualTo(corporacion.toString());
        assertThat((String) JsonPath.read(yo, "$.entidadActiva.nombre")).isEqualTo("Corporación de prueba");
        assertThat((String) JsonPath.read(yo, "$.entidadActiva.tipo")).isEqualTo("CORPORACION");
        assertThat((List<?>) JsonPath.read(yo, "$.entidades")).hasSize(1);
        assertThat((List<?>) JsonPath.read(yo, "$.permisos")).isEmpty();
    }

    @Test
    void sinEntidadesNoHayEntidadActivaYLosDatosDeNegocioPidenElegirla() throws Exception {
        navegador.entrar(Persona.nueva("Sin entidad", "hermano"));

        String yo = yo();
        assertThat((Object) JsonPath.read(yo, "$.entidadActiva")).isNull();
        assertThat((List<?>) JsonPath.read(yo, "$.entidades")).isEmpty();

        MvcResult notas = navegador.hacer(get(NOTAS));
        assertThat(notas.getResponse().getStatus()).isEqualTo(409);
        assertThat(error(notas)).isEqualTo("sin_entidad_activa");
    }

    @Test
    void conVariasEntidadesHayQueElegirYElCambioRotaLaSesion() throws Exception {
        Persona luis = Persona.nueva("Luis", "hermano");
        datos.usuarioEn(luis, corporacion, cofradia);
        navegador.entrar(luis);

        String yo = yo();
        assertThat((Object) JsonPath.read(yo, "$.entidadActiva")).isNull();
        assertThat((List<String>) JsonPath.read(yo, "$.entidades[*].nombre"))
                .containsExactly("Cofradía de prueba", "Corporación de prueba");

        String sesionPrevia = navegador.cookie(Navegador.COOKIE_SESION);
        MvcResult cambio = cambiar(cofradia);

        assertThat(cambio.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(cambio.getResponse().getContentAsString(), "$.entidadActiva.id"))
                .isEqualTo(cofradia.toString());
        assertThat(navegador.cookie(Navegador.COOKIE_SESION)).isNotNull().isNotEqualTo(sesionPrevia);
        assertThat((String) JsonPath.read(yo(), "$.entidadActiva.tipo")).isEqualTo("COFRADIA");
    }

    @Test
    void trasCambiarDeEntidadLaSiguientePeticionVeLosDatosDeLaNueva() throws Exception {
        Persona eva = Persona.nueva("Eva", "hermano");
        datos.usuarioEn(eva, corporacion, cofradia);
        navegador.entrar(eva);

        cambiar(corporacion);
        crearNota("de la corporación");
        cambiar(cofradia);
        crearNota("de la cofradía");

        String notasCofradia = navegador.hacer(get(NOTAS)).getResponse().getContentAsString();
        assertThat(notasCofradia).contains("de la cofradía").doesNotContain("de la corporación");
        cambiar(corporacion);
        String notasCorporacion = navegador.hacer(get(NOTAS)).getResponse().getContentAsString();
        assertThat(notasCorporacion).contains("de la corporación").doesNotContain("de la cofradía");
    }

    @Test
    void cambiarAUnaEntidadSinMembresiaResponde404() throws Exception {
        Persona rosa = Persona.nueva("Rosa", "hermano");
        datos.usuarioEn(rosa, corporacion);
        navegador.entrar(rosa);

        MvcResult ajena = cambiar(cofradia);
        MvcResult inexistente = cambiar(UUID.randomUUID());

        assertThat(ajena.getResponse().getStatus()).isEqualTo(404);
        assertThat(error(ajena)).isEqualTo("no_encontrado");
        assertThat(ajena.getResponse().getContentAsString()).isEqualTo(inexistente.getResponse().getContentAsString());
        assertThat((String) JsonPath.read(yo(), "$.entidadActiva.id")).isEqualTo(corporacion.toString());
    }

    @Test
    void cambiarConUnaMembresiaDeBajaResponde404() throws Exception {
        Persona juan = Persona.nueva("Juan", "hermano");
        UUID usuario = datos.usuarioEn(juan, corporacion, cofradia);
        datos.bajaMembresia(usuario, cofradia);
        navegador.entrar(juan);

        assertThat(cambiar(cofradia).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void elCambioExigeTokenCsrfYUnIdValido() throws Exception {
        Persona pilar = Persona.nueva("Pilar", "hermano");
        datos.usuarioEn(pilar, corporacion, cofradia);
        navegador.entrar(pilar);

        MvcResult sinCsrf = navegador.hacer(put("/api/yo/entidad-activa")
                .contentType(MediaType.APPLICATION_JSON).content("{\"entidadId\": \"" + cofradia + "\"}"));
        MvcResult sinId = navegador.hacerConCsrf(put("/api/yo/entidad-activa")
                .contentType(MediaType.APPLICATION_JSON).content("{}"));
        MvcResult idInvalido = navegador.hacerConCsrf(put("/api/yo/entidad-activa")
                .contentType(MediaType.APPLICATION_JSON).content("{\"entidadId\": \"no-es-un-uuid\"}"));

        assertThat(sinCsrf.getResponse().getStatus()).isEqualTo(403);
        assertThat(sinId.getResponse().getStatus()).isEqualTo(422);
        assertThat(idInvalido.getResponse().getStatus()).isEqualTo(400);
        assertThat((Object) JsonPath.read(yo(), "$.entidadActiva")).isNull();
    }

    @Test
    void siSeRetiraLaMembresiaLaSesionSeQuedaSinEntidadActiva() throws Exception {
        Persona inés = Persona.nueva("Inés", "hermano");
        UUID usuario = datos.usuarioEn(inés, corporacion, cofradia);
        navegador.entrar(inés);
        cambiar(corporacion);
        crearNota("privada");

        datos.bajaMembresia(usuario, corporacion);

        MvcResult notas = navegador.hacer(get(NOTAS));
        assertThat(notas.getResponse().getStatus()).isEqualTo(409);
        assertThat(notas.getResponse().getContentAsString()).doesNotContain("privada");
        // Le queda una sola entidad: en la siguiente petición se activa sola.
        assertThat((String) JsonPath.read(yo(), "$.entidadActiva.id")).isEqualTo(cofradia.toString());
    }

    @Test
    void unaEntidadSuspendidaRechazaLasPeticionesCon403() throws Exception {
        Persona sara = Persona.nueva("Sara", "hermano");
        datos.usuarioEn(sara, corporacion, cofradia);
        navegador.entrar(sara);
        cambiar(corporacion);

        datos.estadoEntidad(corporacion, "SUSPENDIDA");

        MvcResult notas = navegador.hacer(get(NOTAS));
        assertThat(notas.getResponse().getStatus()).isEqualTo(403);
        assertThat(error(notas)).isEqualTo("entidad_suspendida");
        // Puede ver quién es, elegir otra entidad y salir.
        String yo = yo();
        assertThat((Object) JsonPath.read(yo, "$.entidadActiva")).isNull();
        assertThat((List<String>) JsonPath.read(yo, "$.entidades[*].id")).containsExactly(cofradia.toString());
        assertThat(cambiar(cofradia).getResponse().getStatus()).isEqualTo(200);
        assertThat(navegador.hacer(get(NOTAS)).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void noSePuedeCambiarAUnaEntidadSuspendida() throws Exception {
        Persona marta = Persona.nueva("Marta", "hermano");
        datos.usuarioEn(marta, corporacion, cofradia);
        datos.estadoEntidad(cofradia, "SUSPENDIDA");
        navegador.entrar(marta);

        // La suspendida no cuenta: con una sola entidad posible, se activa sola.
        assertThat((String) JsonPath.read(yo(), "$.entidadActiva.id")).isEqualTo(corporacion.toString());

        MvcResult cambio = cambiar(cofradia);
        assertThat(cambio.getResponse().getStatus()).isEqualTo(403);
        assertThat(error(cambio)).isEqualTo("entidad_suspendida");
    }

    @Test
    void unaEntidadEnSoloLecturaPermiteEntrar() throws Exception {
        Persona olga = Persona.nueva("Olga", "hermano");
        datos.usuarioEn(olga, corporacion);
        datos.estadoEntidad(corporacion, "SOLO_LECTURA");
        navegador.entrar(olga);

        assertThat(navegador.hacer(get(NOTAS)).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void unUsuarioBloqueadoPierdeLaSesionEnCualquierPeticion() throws Exception {
        Persona bea = Persona.nueva("Bea", "hermano");
        datos.usuarioEn(bea, corporacion);
        navegador.entrar(bea);
        jdbc.update("UPDATE usuario SET estado = 'BLOQUEADO' WHERE sub = ?", bea.sub());

        MvcResult notas = navegador.hacer(get(NOTAS));

        assertThat(notas.getResponse().getStatus()).isEqualTo(401);
        jdbc.update("UPDATE usuario SET estado = 'ACTIVO' WHERE sub = ?", bea.sub());
        assertThat(navegador.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(401);
    }

    private String yo() throws Exception {
        MvcResult yo = navegador.hacer(get("/api/yo"));
        assertThat(yo.getResponse().getStatus()).isEqualTo(200);
        return yo.getResponse().getContentAsString();
    }

    private MvcResult cambiar(UUID entidad) throws Exception {
        return navegador.hacerConCsrf(put("/api/yo/entidad-activa")
                .contentType(MediaType.APPLICATION_JSON).content("{\"entidadId\": \"" + entidad + "\"}"));
    }

    private void crearNota(String texto) throws Exception {
        MvcResult creada = navegador.hacerConCsrf(post(NOTAS)
                .contentType(MediaType.APPLICATION_JSON).content("{\"texto\": \"" + texto + "\"}"));
        assertThat(creada.getResponse().getStatus()).isEqualTo(201);
    }

    private static String error(MvcResult resultado) throws Exception {
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.error");
    }
}

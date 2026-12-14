package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Mailpit;
import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.comun.correo.ColaCorreoPrueba;

/**
 * Perfil {@code dev}: el correo de prueba llega a Mailpit, a la persona que ha entrado, con la marca de
 * su entidad activa (lo que pide «Hecho cuando» de S07).
 */
@ActiveProfiles("dev")
class CorreoPruebaDevIT extends PruebaAccesoCruzado {

    private final Mailpit mailpit = new Mailpit(ruta -> urlMailpit(ruta));

    @Autowired
    ApplicationContext contexto;

    @Test
    void elCorreoDePruebaLlegaALaPersonaConLaMarcaDeSuEntidad() throws Exception {
        String email = jdbc.queryForObject(
                "SELECT u.email FROM usuario u JOIN membresia m ON m.usuario_id = u.id WHERE m.entidad_id = ?",
                String.class, entidadB);

        MvcResult respuesta = deB.hacerConCsrf(post("/api/dev/correo-prueba"));
        assertThat(respuesta.getResponse().getStatus()).isEqualTo(202);
        UUID id = UUID.fromString(JsonPath.read(respuesta.getResponse().getContentAsString(), "$.id"));
        assertThat(jdbc.queryForObject("SELECT entidad_id FROM correo_saliente WHERE id = ?", UUID.class, id))
                .isEqualTo(entidadB);

        enviarCola();

        List<String> recibidos = mailpit.mensajesPara(email);
        assertThat(recibidos).hasSize(1);
        String mensaje = mailpit.mensaje(recibidos.getFirst());
        assertThat((String) JsonPath.read(mensaje, "$.From.Name")).isEqualTo("Cofradía B de prueba vía Mananta");
        assertThat((String) JsonPath.read(mensaje, "$.Subject")).isEqualTo("Correo de prueba de Cofradía B de prueba");
        assertThat((String) JsonPath.read(mensaje, "$.HTML")).contains("Persona de B").contains("Cofradía B de prueba");
    }

    @Test
    void sinSesionNoSeEnvia() throws Exception {
        Navegador anonimo = new Navegador(mvc, AUTH);
        assertThat(anonimo.hacerConCsrf(post("/api/dev/correo-prueba")).getResponse().getStatus()).isEqualTo(401);
    }

    private void enviarCola() {
        ColaCorreoPrueba.enviarPendientes(contexto);
    }
}

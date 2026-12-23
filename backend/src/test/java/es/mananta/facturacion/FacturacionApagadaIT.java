package es.mananta.facturacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** La facturación tal como se entrega: apagada en toda la aplicación, aunque una entidad la tuviera activada (S43). */
@TestPropertySource(properties = "mananta.facturacion.habilitada=false")
class FacturacionApagadaIT extends PruebaAccesoCruzado {

    @Autowired
    private ApplicationContext contexto;

    @Test
    void noSeOfreceNoTieneApiYNoEnviaNada() throws Exception {
        jdbc.update("INSERT INTO entidad_modulo (id, entidad_id, modulo, activo) VALUES (?, ?, 'FACTURACION', true)",
                UUID.randomUUID(), entidadA);
        Persona persona = Persona.nueva("Administración de A", "hermano");
        datos.perfil(datos.usuarioEn(persona, entidadA), entidadA, "ADMINISTRADOR");
        Navegador administrador = entrar(persona, entidadA);

        String configuracion = administrador.hacer(get("/api/entidad/configuracion")).getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(configuracion, "$.modulos[*].modulo"))
                .containsExactly("RESERVAS", "DONATIVOS");
        assertThat(administrador.hacer(get("/api/yo")).getResponse().getContentAsString())
                .doesNotContain("\"FACTURACION\"");
        assertThat(administrador.hacer(get("/api/facturacion/facturas")).getResponse().getStatus()).isEqualTo(404);
        assertThat(administrador.hacer(get("/api/facturacion/estado")).getResponse().getStatus()).isEqualTo(404);
        assertThat(administrador.hacerConCsrf(put("/api/entidad/configuracion/modulos/FACTURACION")
                .contentType(MediaType.APPLICATION_JSON).content("{\"activo\": true}")).getResponse().getStatus())
                .isEqualTo(404);
        assertThat(contexto.getBeansOfType(EnvioRegistros.class)).isEmpty();
        assertThat(contexto.getBeansOfType(ClienteAeat.class)).isEmpty();
    }
}

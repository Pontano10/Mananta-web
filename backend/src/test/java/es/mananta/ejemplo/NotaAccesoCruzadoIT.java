package es.mananta.ejemplo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.jayway.jsonpath.JsonPath;

import es.mananta.PruebaAccesoCruzado;

/** El kit de acceso cruzado aplicado al recurso de ejemplo {@code nota} (S05). */
class NotaAccesoCruzadoIT extends PruebaAccesoCruzado {

    private static final String NOTAS = "/api/pruebas/notas";

    @Test
    void unaNotaDeANoSePuedeLeerModificarNiBorrarDesdeB() throws Exception {
        String nota = crearComoA(NOTAS, "{\"texto\": \"Reunión de junta\"}");

        comprobarInaccesibleDesdeB(nota, "{\"texto\": \"cambiada desde B\"}");
    }

    @Test
    void elListadoDeBNoIncluyeLasNotasDeA() throws Exception {
        String nota = crearComoA(NOTAS, "{\"texto\": \"Solo para A\"}");
        crearComoB("{\"texto\": \"Solo para B\"}");

        comprobarListadoDeBSinIds(NOTAS, idDe(nota));
        String listadoB = deB.hacer(get(NOTAS)).getResponse().getContentAsString();
        assertThat(listadoB).contains("Solo para B").doesNotContain("Solo para A");
    }

    @Test
    void unIdInexistenteRespondeIgualQueUnoDeOtraEntidad() throws Exception {
        String nota = crearComoA(NOTAS, "{\"texto\": \"x\"}");

        String ajeno = deB.hacer(get(nota)).getResponse().getContentAsString();
        String inexistente = deB.hacer(get(NOTAS + "/" + UUID.randomUUID())).getResponse().getContentAsString();

        // Solo cambia «instance» (la ruta pedida): estado, código y textos son idénticos.
        assertThat(sinInstancia(ajeno)).isEqualTo(sinInstancia(inexistente));
    }

    @Test
    void desdeSuEntidadSePuedeLeerModificarYBorrar() throws Exception {
        String nota = crearComoA(NOTAS, "{\"texto\": \"original\"}");

        deA.hacerConCsrf(put(nota).contentType(MediaType.APPLICATION_JSON).content("{\"texto\": \"nuevo\"}"));
        assertThat((String) JsonPath.read(deA.hacer(get(nota)).getResponse().getContentAsString(), "$.texto"))
                .isEqualTo("nuevo");
        assertThat(jdbc.queryForObject("SELECT entidad_id FROM nota_prueba WHERE id = ?::uuid", UUID.class,
                idDe(nota))).isEqualTo(entidadA);

        assertThat(deA.hacerConCsrf(delete(nota)).getResponse().getStatus()).isEqualTo(204);
        assertThat(deA.hacer(get(nota)).getResponse().getStatus()).isEqualTo(404);
    }

    private static String sinInstancia(String problema) {
        return problema.replaceAll("\"instance\":\"[^\"]*\",?", "");
    }

    private void crearComoB(String cuerpo) throws Exception {
        deB.hacerConCsrf(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(NOTAS)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }
}

package es.mananta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.ServidorOidcSimulado.Persona;

/**
 * Kit de pruebas de acceso cruzado (ADR-0003). Obligatorio para todo endpoint de negocio.
 *
 * <p>Prepara dos entidades, A y B, con una persona en cada una y su sesión abierta (con una sola
 * entidad, la entidad activa se elige sola). Uso típico:
 *
 * <pre>{@code
 * class ReciboAccesoCruzadoIT extends PruebaAccesoCruzado {
 *     @Test
 *     void unReciboDeANoSeVeDesdeB() throws Exception {
 *         String recibo = crearComoA("/api/recibos", "{...}");   // ruta del recurso de A
 *         comprobarInaccesibleDesdeB(recibo, "{\"importe\": 1}");
 *         comprobarListadoDeBSinIds("/api/recibos", idDe(recibo));
 *     }
 * }
 * }</pre>
 */
public abstract class PruebaAccesoCruzado extends PruebaIntegracion {

    @Autowired
    protected JdbcTemplate jdbc;

    protected DatosPrueba datos;
    protected UUID entidadA;
    protected UUID entidadB;
    /** Persona con sesión en la entidad A. */
    protected Navegador deA;
    /** Persona con sesión en la entidad B. */
    protected Navegador deB;

    @BeforeEach
    void dosEntidades() throws Exception {
        datos = new DatosPrueba(jdbc);
        entidadA = datos.corporacion("Corporación A de prueba");
        entidadB = datos.cofradia("Cofradía B de prueba");
        Persona personaA = Persona.nueva("Persona de A", "hermano");
        Persona personaB = Persona.nueva("Persona de B", "hermano");
        datos.usuarioEn(personaA, entidadA);
        datos.usuarioEn(personaB, entidadB);
        deA = entrar(personaA, entidadA);
        deB = entrar(personaB, entidadB);
    }

    /** Abre sesión y comprueba que la entidad activa es la esperada. */
    protected Navegador entrar(Persona persona, UUID entidadEsperada) throws Exception {
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(persona);
        String yo = navegador.hacer(get("/api/yo")).getResponse().getContentAsString();
        assertThat((String) JsonPath.read(yo, "$.entidadActiva.id")).isEqualTo(entidadEsperada.toString());
        return navegador;
    }

    /** Crea un recurso desde A (con CSRF) y devuelve su ruta {@code base/{id}}. */
    protected String crearComoA(String rutaBase, String cuerpoJson) throws Exception {
        MvcResult creado = deA.hacerConCsrf(post(rutaBase).contentType(MediaType.APPLICATION_JSON).content(cuerpoJson));
        assertThat(creado.getResponse().getStatus()).as("alta desde A").isIn(200, 201);
        String id = JsonPath.read(creado.getResponse().getContentAsString(), "$.id");
        return rutaBase + "/" + id;
    }

    /**
     * Desde B, GET, PUT, PATCH y DELETE sobre un recurso de A responden {@code 404 no_encontrado},
     * igual que un ID inexistente, y el recurso sigue intacto para A.
     */
    protected void comprobarInaccesibleDesdeB(String rutaRecursoDeA, String cuerpoJson) throws Exception {
        String antes = deA.hacer(get(rutaRecursoDeA)).getResponse().getContentAsString();

        comprobar404(deB.hacer(get(rutaRecursoDeA)), "GET");
        comprobar404(deB.hacerConCsrf(conCuerpo(put(rutaRecursoDeA), cuerpoJson)), "PUT");
        comprobar404(deB.hacerConCsrf(conCuerpo(patch(rutaRecursoDeA), cuerpoJson)), "PATCH");
        comprobar404(deB.hacerConCsrf(delete(rutaRecursoDeA)), "DELETE");

        MvcResult despues = deA.hacer(get(rutaRecursoDeA));
        assertThat(despues.getResponse().getStatus()).as("el recurso sigue existiendo para A").isEqualTo(200);
        assertThat(despues.getResponse().getContentAsString()).as("y no ha cambiado").isEqualTo(antes);
    }

    /** El listado visto desde B no contiene ninguno de los identificadores (de A). */
    protected void comprobarListadoDeBSinIds(String rutaListado, String... idsDeA) throws Exception {
        MvcResult listado = deB.hacer(get(rutaListado));
        assertThat(listado.getResponse().getStatus()).isEqualTo(200);
        String cuerpo = listado.getResponse().getContentAsString();
        for (String id : idsDeA) {
            assertThat(cuerpo).as("el listado de B no incluye datos de A").doesNotContain(id);
        }
    }

    /** Último segmento de una ruta {@code base/{id}}. */
    protected static String idDe(String rutaRecurso) {
        return rutaRecurso.substring(rutaRecurso.lastIndexOf('/') + 1);
    }

    private static MockHttpServletRequestBuilder conCuerpo(MockHttpServletRequestBuilder peticion, String cuerpo) {
        return peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    private static void comprobar404(MvcResult resultado, String metodo) throws Exception {
        assertThat(resultado.getResponse().getStatus()).as(metodo + " desde la otra entidad").isEqualTo(404);
        assertThat((String) JsonPath.read(resultado.getResponse().getContentAsString(), "$.error"))
                .as(metodo + " responde como un recurso inexistente").isEqualTo("no_encontrado");
    }
}

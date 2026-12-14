package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/**
 * Vinculación de un acceso pendiente en el login (S09): solo con el correo verificado igual al de la
 * invitación. El Administrador invitado entra y ve solo su entidad (kit de acceso cruzado: entidades A
 * y B, cada una con una persona).
 */
class VinculacionInvitacionIT extends PruebaAccesoCruzado {

    private static final String API = "/api/plataforma/entidades";
    private static final String NOTAS = "/api/pruebas/notas";

    Navegador superAdmin;

    @BeforeEach
    void preparar() throws Exception {
        AUTH.olvidarFallos();
        perfilAdministrador(entidadA);
        perfilAdministrador(entidadB);
        superAdmin = new Navegador(mvc, AUTH);
        superAdmin.entrar(Persona.nueva("Sofía SuperAdmin", "superadmin"));
    }

    @Test
    void elAdministradorInvitadoEntraEnSuEntidadConElPerfilDeAdministrador() throws Exception {
        Persona ana = Persona.nueva("Ana Administradora", "hermano");
        String acceso = invitar(entidadA, ana.email().toUpperCase());

        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(ana);
        String yo = navegador.hacer(get("/api/yo")).getResponse().getContentAsString();

        assertThat((String) JsonPath.read(yo, "$.entidadActiva.id")).isEqualTo(entidadA.toString());
        assertThat((List<String>) JsonPath.read(yo, "$.entidades[*].id")).containsExactly(entidadA.toString());
        assertThat(estado(acceso)).isEqualTo("ACEPTADO");
        assertThat(perfilesDe(ana, entidadA)).containsExactly("ADMINISTRADOR");
        assertThat(jdbc.queryForObject("""
                SELECT a.usuario_id = u.id FROM acceso_pendiente a, usuario u WHERE a.id = ? AND u.sub = ?
                """, Boolean.class, UUID.fromString(acceso), ana.sub())).isTrue();
    }

    @Test
    void unaPersonaQueEntraConOtroCorreoNoRecibeLaMembresia() throws Exception {
        String acceso = invitar(entidadA, InvitacionesIT.correoNuevo());
        Persona otra = Persona.nueva("Quien encontró el enlace", "hermano");

        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(otra);
        String yo = navegador.hacer(get("/api/yo")).getResponse().getContentAsString();

        assertThat((List<?>) JsonPath.read(yo, "$.entidades")).isEmpty();
        assertThat(estado(acceso)).isEqualTo("PENDIENTE");
    }

    @Test
    void conElCorreoSinVerificarNoSeVinculaNada() throws Exception {
        Persona sinVerificar = Persona.nueva("Correo sin verificar", "hermano");
        AUTH.correoSinVerificar(sinVerificar);
        String acceso = invitar(entidadA, sinVerificar.email());

        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(sinVerificar);
        String yo = navegador.hacer(get("/api/yo")).getResponse().getContentAsString();

        assertThat((List<?>) JsonPath.read(yo, "$.entidades")).isEmpty();
        assertThat(estado(acceso)).isEqualTo("PENDIENTE");
    }

    @Test
    void unAccesoCaducadoOAnuladoNoSeVincula() throws Exception {
        Persona tarde = Persona.nueva("Llega tarde", "hermano");
        String caducado = invitar(entidadA, tarde.email());
        jdbc.update("UPDATE acceso_pendiente SET caduca = now() - interval '1 minute' WHERE id = ?",
                UUID.fromString(caducado));
        Persona anulada = Persona.nueva("Invitación anulada", "hermano");
        String deAnulada = invitar(entidadB, anulada.email());
        superAdmin.hacerConCsrf(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete(API + "/" + entidadB + "/invitaciones/" + deAnulada));

        Navegador uno = new Navegador(mvc, AUTH);
        uno.entrar(tarde);
        Navegador dos = new Navegador(mvc, AUTH);
        dos.entrar(anulada);

        assertThat((List<?>) JsonPath.read(uno.hacer(get("/api/yo")).getResponse().getContentAsString(), "$.entidades"))
                .isEmpty();
        assertThat((List<?>) JsonPath.read(dos.hacer(get("/api/yo")).getResponse().getContentAsString(), "$.entidades"))
                .isEmpty();
    }

    @Test
    void elAdministradorDeANoVeNiTocaNadaDeB() throws Exception {
        Persona ana = Persona.nueva("Ana Administradora de A", "hermano");
        invitar(entidadA, ana.email());
        MvcResult notaDeB = deB.hacerConCsrf(post(NOTAS).contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\": \"Solo para B\"}"));
        String idNotaB = JsonPath.read(notaDeB.getResponse().getContentAsString(), "$.id");

        Navegador admin = entrar(ana, entidadA);

        assertThat(admin.hacer(get(NOTAS + "/" + idNotaB)).getResponse().getStatus()).isEqualTo(404);
        assertThat(admin.hacer(get(NOTAS)).getResponse().getContentAsString()).doesNotContain(idNotaB);
        MvcResult cambiar = admin.hacerConCsrf(put("/api/yo/entidad-activa").contentType(MediaType.APPLICATION_JSON)
                .content("{\"entidadId\": \"" + entidadB + "\"}"));
        assertThat(cambiar.getResponse().getStatus()).isEqualTo(404);
        assertThat(admin.hacer(get(API)).getResponse().getStatus()).as("no es SuperAdmin").isEqualTo(403);
        assertThat(admin.hacer(get(API + "/" + entidadB + "/invitaciones")).getResponse().getStatus())
                .isEqualTo(403);
    }

    @Test
    void siYaEraMiembroSeLeAnadeElPerfilSinDuplicarLaMembresia() throws Exception {
        Persona hermano = Persona.nueva("Hermano que será Administrador", "hermano");
        datos.usuarioEn(hermano, entidadA);
        String acceso = invitar(entidadA, hermano.email());

        new Navegador(mvc, AUTH).entrar(hermano);

        assertThat(estado(acceso)).isEqualTo("ACEPTADO");
        assertThat(perfilesDe(hermano, entidadA)).containsExactly("ADMINISTRADOR");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM membresia m JOIN usuario u ON u.id = m.usuario_id
                 WHERE u.sub = ? AND m.entidad_id = ?
                """, Integer.class, hermano.sub(), entidadA)).isEqualTo(1);
    }

    // --- Ayudas ----------------------------------------------------------------------------------------

    private void perfilAdministrador(UUID entidad) {
        jdbc.update("""
                INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable)
                VALUES (?, ?, 'ADMINISTRADOR', 'Administrador', 'BASE', false)
                """, UUID.randomUUID(), entidad);
    }

    private String invitar(UUID entidad, String email) throws Exception {
        MvcResult respuesta = superAdmin.hacerConCsrf(post(API + "/" + entidad + "/invitaciones")
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\": \"" + email + "\"}"));
        assertThat(respuesta.getResponse().getStatus()).isEqualTo(201);
        return JsonPath.read(respuesta.getResponse().getContentAsString(), "$.id");
    }

    private String estado(String acceso) {
        return jdbc.queryForObject("SELECT estado FROM acceso_pendiente WHERE id = ?", String.class,
                UUID.fromString(acceso));
    }

    private List<String> perfilesDe(Persona persona, UUID entidad) {
        return jdbc.queryForList("""
                SELECT p.codigo FROM membresia_perfil mp
                  JOIN membresia m ON m.id = mp.membresia_id
                  JOIN usuario u ON u.id = m.usuario_id
                  JOIN perfil p ON p.id = mp.perfil_id
                 WHERE u.sub = ? AND m.entidad_id = ? AND m.estado = 'ACTIVA'
                """, String.class, persona.sub(), entidad);
    }
}

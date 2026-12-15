package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Usuarios de la entidad (S13): perfiles, bloqueo, retirada, invitaciones y reglas del Administrador. */
class UsuariosEntidadIT extends PruebaAccesoCruzado {

    private static final String USUARIOS = "/api/entidad/usuarios";
    private static final String INVITACIONES = "/api/entidad/invitaciones";
    private static final String TESORERIA = "/api/tesoreria/prueba";

    @BeforeEach
    void administradoresYPerfiles() {
        AUTH.olvidarFallos();
        datos.perfil(usuarioDe(deA), entidadA, "ADMINISTRADOR");
        datos.perfil(usuarioDe(deB), entidadB, "ADMINISTRADOR");
        for (UUID entidad : List.of(entidadA, entidadB)) {
            for (String codigo : List.of("HERMANO", "TESORERIA", "SECRETARIA")) {
                jdbc.update("""
                        INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable)
                        VALUES (?, ?, ?, ?, 'BASE', false) ON CONFLICT (entidad_id, codigo) DO NOTHING""",
                        UUID.randomUUID(), entidad, codigo, codigo);
            }
        }
        // Tesorería puede editar Tesorería (para comprobar que los perfiles nuevos se aplican).
        jdbc.update("""
                INSERT INTO permiso_perfil (id, entidad_id, perfil_id, modulo, nivel)
                SELECT gen_random_uuid(), entidad_id, id, 'TESORERIA', 'EDITAR' FROM perfil
                 WHERE entidad_id = ? AND codigo = 'TESORERIA' ON CONFLICT DO NOTHING""", entidadA);
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void retirarElAccesoLeQuitaLaEntidadEnLaSiguientePeticion() throws Exception {
        Persona persona = Persona.nueva("Hermana a retirar", "hermano");
        Navegador navegador = personaDeA(persona, "TESORERIA");
        assertThat(navegador.hacer(get(TESORERIA)).getResponse().getStatus()).isEqualTo(200);

        MvcResult retirada = deA.hacerConCsrf(delete(USUARIOS + "/" + membresia(persona, entidadA)));

        assertThat(retirada.getResponse().getStatus()).isEqualTo(204);
        assertThat(navegador.hacer(get(TESORERIA)).getResponse().getStatus()).isIn(403, 409);
        String yo = navegador.hacer(get("/api/yo")).getResponse().getContentAsString();
        assertThat((Object) JsonPath.read(yo, "$.entidadActiva")).isNull();
        assertThat(jdbc.queryForObject("SELECT estado FROM membresia WHERE id = ?", String.class,
                membresia(persona, entidadA, "BAJA"))).isEqualTo("BAJA");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM membresia_perfil WHERE membresia_id = ?", Long.class,
                membresia(persona, entidadA, "BAJA"))).isZero();
        // Ya no sale en el listado.
        assertThat(deA.hacer(get(USUARIOS)).getResponse().getContentAsString()).doesNotContain(persona.email());
    }

    @Test
    void unAdministradorNoPuedeQuitarseASiMismoElPerfilDeAdministrador() throws Exception {
        UUID propia = membresiaDe(deA, entidadA);

        MvcResult cambio = cambiarPerfiles(deA, propia, "\"HERMANO\"");

        assertThat(cambio.getResponse().getStatus()).isEqualTo(409);
        assertThat(error(cambio)).isEqualTo("accion_sobre_si_mismo");
        assertThat(perfiles(propia)).containsExactly("ADMINISTRADOR");
        // Sí puede añadirse otros perfiles sin perder el suyo.
        assertThat(cambiarPerfiles(deA, propia, "\"ADMINISTRADOR\", \"TESORERIA\"").getResponse().getStatus())
                .isEqualTo(200);
        assertThat(perfiles(propia)).containsExactlyInAnyOrder("ADMINISTRADOR", "TESORERIA");
    }

    // --- Listado ---------------------------------------------------------------------------------

    @Test
    void elListadoMuestraPerfilesEstadoYQuienSoyYSeFiltra() throws Exception {
        Persona tesorera = Persona.nueva("Tesorera Buscable", "hermano");
        personaDeA(tesorera, "TESORERIA");
        deA.hacerConCsrf(post(USUARIOS + "/" + membresia(tesorera, entidadA) + "/bloquear"));

        String cuerpo = deA.hacer(get(USUARIOS)).getResponse().getContentAsString();
        assertThat((Integer) JsonPath.read(cuerpo, "$.total")).isEqualTo(2);
        assertThat((List<String>) JsonPath.read(cuerpo, "$.elementos[?(@.yo == true)].perfiles[*]"))
                .containsExactly("ADMINISTRADOR");
        assertThat((List<String>) JsonPath.read(cuerpo, "$.elementos[?(@.nombre == 'Tesorera Buscable')].estado"))
                .containsExactly("BLOQUEADA");

        String filtrado = deA.hacer(get(USUARIOS).param("buscar", "buscable")).getResponse().getContentAsString();
        assertThat((List<String>) JsonPath.read(filtrado, "$.elementos[*].nombre")).containsExactly("Tesorera Buscable");
        // Los comodines de LIKE se buscan como texto.
        String comodin = deA.hacer(get(USUARIOS).param("buscar", "%")).getResponse().getContentAsString();
        assertThat((Integer) JsonPath.read(comodin, "$.total")).isZero();
    }

    // --- Perfiles --------------------------------------------------------------------------------

    @Test
    void cambiarLosPerfilesSeAplicaEnLaSiguientePeticionYQuedaAuditado() throws Exception {
        Persona persona = Persona.nueva("Hermano con cargo nuevo", "hermano");
        Navegador navegador = personaDeA(persona, "HERMANO");
        assertThat(navegador.hacer(get(TESORERIA)).getResponse().getStatus()).isEqualTo(403);
        UUID id = membresia(persona, entidadA);

        MvcResult cambio = cambiarPerfiles(deA, id, "\"HERMANO\", \"TESORERIA\", \"TESORERIA\"");

        assertThat(cambio.getResponse().getStatus()).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(cambio.getResponse().getContentAsString(), "$.perfiles"))
                .containsExactlyInAnyOrder("HERMANO", "TESORERIA");
        assertThat(navegador.hacerConCsrf(post(TESORERIA)).getResponse().getStatus()).isEqualTo(200);
        String detalle = jdbc.queryForObject("""
                SELECT detalle::text FROM auditoria WHERE accion = 'usuario.perfiles' AND recurso_id = ?""",
                String.class, id.toString());
        assertThat(detalle).contains("HERMANO,TESORERIA").doesNotContain(persona.email());
    }

    @Test
    void perfilesVaciosODesconocidosSeRechazan() throws Exception {
        Persona persona = Persona.nueva("Hermano sin cambios", "hermano");
        personaDeA(persona, "HERMANO");
        UUID id = membresia(persona, entidadA);

        assertThat(error(cambiarPerfiles(deA, id, ""))).isEqualTo("validacion");
        assertThat(error(cambiarPerfiles(deA, id, "\"COCINERO\""))).isEqualTo("validacion");
        assertThat(perfiles(id)).containsExactly("HERMANO");
    }

    @Test
    void soloUnAdministradorDaOQuitaElPerfilDeAdministrador() throws Exception {
        // Un cargo con ACCESOS:EDITAR gestiona usuarios, pero no la administración.
        jdbc.update("""
                INSERT INTO permiso_perfil (id, entidad_id, perfil_id, modulo, nivel)
                SELECT gen_random_uuid(), entidad_id, id, 'ACCESOS', 'EDITAR' FROM perfil
                 WHERE entidad_id = ? AND codigo = 'SECRETARIA'""", entidadA);
        Persona secretaria = Persona.nueva("Secretaria con accesos", "hermano");
        Navegador gestora = personaDeA(secretaria, "SECRETARIA");
        Persona otro = Persona.nueva("Hermano cualquiera", "hermano");
        personaDeA(otro, "HERMANO");
        UUID idOtro = membresia(otro, entidadA);
        UUID admin = membresiaDe(deA, entidadA);

        assertThat(cambiarPerfiles(gestora, idOtro, "\"HERMANO\", \"TESORERIA\"").getResponse().getStatus())
                .isEqualTo(200);
        assertThat(error(cambiarPerfiles(gestora, idOtro, "\"ADMINISTRADOR\""))).isEqualTo("solo_administrador");
        assertThat(error(cambiarPerfiles(gestora, membresia(secretaria, entidadA), "\"SECRETARIA\", \"ADMINISTRADOR\"")))
                .isEqualTo("solo_administrador");
        assertThat(error(cambiarPerfiles(gestora, admin, "\"HERMANO\""))).isEqualTo("solo_administrador");
        assertThat(error(gestora.hacerConCsrf(post(USUARIOS + "/" + admin + "/bloquear")))).isEqualTo("solo_administrador");
        assertThat(error(gestora.hacerConCsrf(delete(USUARIOS + "/" + admin)))).isEqualTo("solo_administrador");
        assertThat(error(invitar(gestora, "nuevo-admin@ejemplo.test", "\"ADMINISTRADOR\"")))
                .isEqualTo("solo_administrador");
        assertThat(perfiles(admin)).containsExactly("ADMINISTRADOR");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM auditoria WHERE resultado = 'DENEGADO' AND detalle::text LIKE '%solo_administrador%'""",
                Long.class)).isGreaterThanOrEqualTo(6);
    }

    @Test
    void laEntidadConservaSiempreUnAdministrador() throws Exception {
        Persona segunda = Persona.nueva("Segunda administradora", "hermano");
        Navegador otraAdmin = personaDeA(segunda, "ADMINISTRADOR");
        UUID idSegunda = membresia(segunda, entidadA);
        UUID primera = membresiaDe(deA, entidadA);

        // Con dos, una puede quitar a la otra.
        assertThat(cambiarPerfiles(deA, idSegunda, "\"HERMANO\"").getResponse().getStatus()).isEqualTo(200);
        assertThat(otraAdmin.hacer(get(USUARIOS)).getResponse().getStatus()).isEqualTo(403);
        // Y la que queda no se puede quitar ni bloquear ni retirar a sí misma.
        assertThat(error(deA.hacerConCsrf(post(USUARIOS + "/" + primera + "/bloquear")))).isEqualTo("accion_sobre_si_mismo");
        assertThat(error(deA.hacerConCsrf(delete(USUARIOS + "/" + primera)))).isEqualTo("accion_sobre_si_mismo");
        assertThat(perfiles(primera)).containsExactly("ADMINISTRADOR");
    }

    @Test
    void dosAdministradoresQueSeRetiranALaVezDejanAUnoDeLosDos() throws Exception {
        Persona segunda = Persona.nueva("Administradora simultánea", "hermano");
        Navegador otraAdmin = personaDeA(segunda, "ADMINISTRADOR");
        UUID idSegunda = membresia(segunda, entidadA);
        UUID primera = membresiaDe(deA, entidadA);

        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> unaQuitaALaOtra = () -> {
                salida.await();
                return deA.hacerConCsrf(delete(USUARIOS + "/" + idSegunda)).getResponse().getStatus();
            };
            Callable<Integer> laOtraALaUna = () -> {
                salida.await();
                return otraAdmin.hacerConCsrf(delete(USUARIOS + "/" + primera)).getResponse().getStatus();
            };
            Future<Integer> uno = hilos.submit(unaQuitaALaOtra);
            Future<Integer> dos = hilos.submit(laOtraALaUna);
            salida.countDown();
            assertThat(List.of(uno.get(), dos.get())).contains(204);
        } finally {
            hilos.shutdownNow();
        }

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM membresia m JOIN membresia_perfil mp ON mp.membresia_id = m.id
                  JOIN perfil p ON p.id = mp.perfil_id
                 WHERE m.entidad_id = ? AND m.estado = 'ACTIVA' AND p.codigo = 'ADMINISTRADOR'""",
                Long.class, entidadA)).isEqualTo(1);
    }

    // --- Bloqueo ---------------------------------------------------------------------------------

    @Test
    void bloquearImpideEntrarEnLaEntidadYDesbloquearLaDevuelveConSusPerfiles() throws Exception {
        Persona persona = Persona.nueva("Hermano de A y de B", "hermano");
        UUID usuario = datos.usuarioEn(persona, entidadA, entidadB);
        datos.perfil(usuario, entidadA, "TESORERIA");
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(persona);
        cambiarEntidad(navegador, entidadA);
        UUID id = membresia(persona, entidadA);

        MvcResult bloqueo = deA.hacerConCsrf(json(post(USUARIOS + "/" + id + "/bloquear"), "{\"motivo\": \"Impago\"}"));

        assertThat(bloqueo.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(bloqueo.getResponse().getContentAsString(), "$.estado")).isEqualTo("BLOQUEADA");
        String yo = navegador.hacer(get("/api/yo")).getResponse().getContentAsString();
        assertThat((Object) JsonPath.read(yo, "$.entidadActiva")).isNull();
        // En B sigue igual.
        assertThat((List<String>) JsonPath.read(yo, "$.entidades[*].id")).containsExactly(entidadB.toString());
        assertThat(navegador.hacerConCsrf(json(put("/api/yo/entidad-activa"), "{\"entidadId\": \"" + entidadA + "\"}"))
                .getResponse().getStatus()).isNotEqualTo(200);

        assertThat(deA.hacerConCsrf(post(USUARIOS + "/" + id + "/desbloquear")).getResponse().getStatus()).isEqualTo(200);
        cambiarEntidad(navegador, entidadA);
        assertThat(navegador.hacerConCsrf(post(TESORERIA)).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void unaInvitacionNoLevantaUnBloqueo() throws Exception {
        Persona persona = Persona.nueva("Hermano bloqueado reinvitado", "hermano");
        personaDeA(persona, "HERMANO");
        UUID id = membresia(persona, entidadA);
        deA.hacerConCsrf(post(USUARIOS + "/" + id + "/bloquear"));
        // Invitación creada a mano (la API la rechaza con ya_tiene_acceso, ver abajo).
        jdbc.update("""
                INSERT INTO acceso_pendiente (id, entidad_id, email, perfiles, creado_por, caduca)
                VALUES (?, ?, ?, '{ADMINISTRADOR}', ?, now() + interval '1 day')""",
                UUID.randomUUID(), entidadA, persona.email().toLowerCase(), usuarioDe(deA));

        new Navegador(mvc, AUTH).entrar(persona);

        assertThat(jdbc.queryForObject("SELECT estado FROM membresia WHERE id = ?", String.class, id)).isEqualTo("BLOQUEADA");
        assertThat(perfiles(id)).containsExactly("HERMANO");
        assertThat(jdbc.queryForObject("SELECT estado FROM acceso_pendiente WHERE email = ?", String.class,
                persona.email().toLowerCase())).isEqualTo("ANULADO");
    }

    // --- Invitaciones ----------------------------------------------------------------------------

    @Test
    void elAdministradorInvitaConVariosPerfilesYAlEntrarLosTieneSumados() throws Exception {
        Persona nueva = Persona.nueva("Hermana invitada", "hermano");

        MvcResult invitacion = invitar(deA, nueva.email(), "\"HERMANO\", \"TESORERIA\"");

        assertThat(invitacion.getResponse().getStatus()).isEqualTo(201);
        assertThat(AUTH.invitacionesA(nueva.email())).hasSize(1);
        assertThat(deA.hacer(get(INVITACIONES)).getResponse().getContentAsString()).contains(nueva.email());
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(nueva);
        assertThat(navegador.hacerConCsrf(post(TESORERIA)).getResponse().getStatus()).isEqualTo(200);
        assertThat(perfiles(membresia(nueva, entidadA))).containsExactlyInAnyOrder("HERMANO", "TESORERIA");
    }

    @Test
    void noSeInvitaAQuienYaTieneAcceso() throws Exception {
        Persona persona = Persona.nueva("Hermano ya dentro", "hermano");
        personaDeA(persona, "HERMANO");

        MvcResult repetida = invitar(deA, persona.email().toUpperCase(), "\"TESORERIA\"");

        assertThat(repetida.getResponse().getStatus()).isEqualTo(409);
        assertThat(error(repetida)).isEqualTo("ya_tiene_acceso");
    }

    @Test
    void reenviarYAnularDesdeLaEntidad() throws Exception {
        String id = JsonPath.read(invitar(deA, "reenviable@ejemplo.test", "\"HERMANO\"").getResponse()
                .getContentAsString(), "$.id");

        MvcResult reenviada = deA.hacerConCsrf(post(INVITACIONES + "/" + id + "/reenviar"));
        assertThat(reenviada.getResponse().getStatus()).isEqualTo(201);
        String nueva = JsonPath.read(reenviada.getResponse().getContentAsString(), "$.id");

        MvcResult anulada = deA.hacerConCsrf(delete(INVITACIONES + "/" + nueva));
        assertThat(anulada.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(anulada.getResponse().getContentAsString(), "$.estado")).isEqualTo("ANULADO");
    }

    // --- Autorización y acceso cruzado ------------------------------------------------------------

    @Test
    void sinAccesosNoSeVenNiSeCambianLosUsuarios() throws Exception {
        Persona persona = Persona.nueva("Tesorero sin accesos", "hermano");
        Navegador tesorero = personaDeA(persona, "TESORERIA");
        UUID admin = membresiaDe(deA, entidadA);

        assertThat(tesorero.hacer(get(USUARIOS)).getResponse().getStatus()).isEqualTo(403);
        assertThat(tesorero.hacer(get(INVITACIONES)).getResponse().getStatus()).isEqualTo(403);
        assertThat(cambiarPerfiles(tesorero, admin, "\"HERMANO\"").getResponse().getStatus()).isEqualTo(403);
        assertThat(tesorero.hacerConCsrf(delete(USUARIOS + "/" + admin)).getResponse().getStatus()).isEqualTo(403);
        assertThat(invitar(tesorero, "colado@ejemplo.test", "\"HERMANO\"").getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void conAccesosVerSeConsultaPeroNoSeCambia() throws Exception {
        jdbc.update("""
                INSERT INTO permiso_perfil (id, entidad_id, perfil_id, modulo, nivel)
                SELECT gen_random_uuid(), entidad_id, id, 'ACCESOS', 'VER' FROM perfil
                 WHERE entidad_id = ? AND codigo = 'SECRETARIA'""", entidadA);
        Persona persona = Persona.nueva("Secretario que consulta", "hermano");
        Navegador consultor = personaDeA(persona, "SECRETARIA");

        assertThat(consultor.hacer(get(USUARIOS)).getResponse().getStatus()).isEqualTo(200);
        assertThat(consultor.hacerConCsrf(post(USUARIOS + "/" + membresiaDe(deA, entidadA) + "/bloquear"))
                .getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void elAdministradorDeBNoVeNiTocaLosUsuariosNiLasInvitacionesDeA() throws Exception {
        Persona persona = Persona.nueva("Hermano solo de A", "hermano");
        personaDeA(persona, "HERMANO");
        UUID id = membresia(persona, entidadA);
        String invitacion = JsonPath.read(invitar(deA, "solo-de-a@ejemplo.test", "\"HERMANO\"").getResponse()
                .getContentAsString(), "$.id");

        assertThat(deB.hacer(get(USUARIOS + "/" + id)).getResponse().getStatus()).isEqualTo(404);
        assertThat(error(cambiarPerfiles(deB, id, "\"ADMINISTRADOR\""))).isEqualTo("no_encontrado");
        assertThat(error(deB.hacerConCsrf(post(USUARIOS + "/" + id + "/bloquear")))).isEqualTo("no_encontrado");
        assertThat(error(deB.hacerConCsrf(post(USUARIOS + "/" + id + "/desbloquear")))).isEqualTo("no_encontrado");
        assertThat(error(deB.hacerConCsrf(delete(USUARIOS + "/" + id)))).isEqualTo("no_encontrado");
        assertThat(deB.hacer(get(INVITACIONES + "/" + invitacion)).getResponse().getStatus()).isEqualTo(404);
        assertThat(deB.hacerConCsrf(post(INVITACIONES + "/" + invitacion + "/reenviar")).getResponse().getStatus())
                .isEqualTo(404);
        assertThat(deB.hacerConCsrf(delete(INVITACIONES + "/" + invitacion)).getResponse().getStatus()).isEqualTo(404);
        comprobarListadoDeBSinIds(USUARIOS, id.toString(), persona.email());
        comprobarListadoDeBSinIds(INVITACIONES, invitacion);
        assertThat(perfiles(id)).containsExactly("HERMANO");
        assertThat(jdbc.queryForObject("SELECT estado FROM membresia WHERE id = ?", String.class, id)).isEqualTo("ACTIVA");
    }

    // --- Utilidades -------------------------------------------------------------------------------

    private Navegador personaDeA(Persona persona, String codigoPerfil) throws Exception {
        datos.perfil(datos.usuarioEn(persona, entidadA), entidadA, codigoPerfil);
        return entrar(persona, entidadA);
    }

    private UUID membresia(Persona persona, UUID entidad) {
        return membresia(persona, entidad, "ACTIVA', 'BLOQUEADA");
    }

    private UUID membresia(Persona persona, UUID entidad, String estados) {
        return jdbc.queryForObject("SELECT m.id FROM membresia m JOIN usuario u ON u.id = m.usuario_id "
                + "WHERE u.sub = ? AND m.entidad_id = ? AND m.estado IN ('" + estados + "')", UUID.class,
                persona.sub(), entidad);
    }

    private UUID membresiaDe(Navegador navegador, UUID entidad) {
        return jdbc.queryForObject("SELECT id FROM membresia WHERE usuario_id = ? AND entidad_id = ? AND estado = 'ACTIVA'",
                UUID.class, usuarioDe(navegador), entidad);
    }

    private UUID usuarioDe(Navegador navegador) {
        try {
            String yo = navegador.hacer(get("/api/yo")).getResponse().getContentAsString();
            return UUID.fromString(JsonPath.read(yo, "$.usuario.id"));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private List<String> perfiles(UUID membresia) {
        return jdbc.queryForList("""
                SELECT p.codigo FROM membresia_perfil mp JOIN perfil p ON p.id = mp.perfil_id
                 WHERE mp.membresia_id = ?""", String.class, membresia);
    }

    private static MvcResult cambiarPerfiles(Navegador navegador, UUID membresia, String perfiles) throws Exception {
        return navegador.hacerConCsrf(json(put(USUARIOS + "/" + membresia + "/perfiles"),
                "{\"perfiles\": [" + perfiles + "]}"));
    }

    private static MvcResult invitar(Navegador navegador, String email, String perfiles) throws Exception {
        return navegador.hacerConCsrf(json(post(INVITACIONES),
                "{\"email\": \"" + email + "\", \"perfiles\": [" + perfiles + "]}"));
    }

    private static void cambiarEntidad(Navegador navegador, UUID entidad) throws Exception {
        MvcResult cambio = navegador.hacerConCsrf(json(put("/api/yo/entidad-activa"),
                "{\"entidadId\": \"" + entidad + "\"}"));
        assertThat(cambio.getResponse().getStatus()).isEqualTo(200);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder peticion, String cuerpo) {
        return peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    private static String error(MvcResult resultado) throws Exception {
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.error");
    }
}

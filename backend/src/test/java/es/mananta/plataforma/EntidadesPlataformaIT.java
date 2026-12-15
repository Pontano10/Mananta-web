package es.mananta.plataforma;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import es.mananta.DatosPrueba;
import es.mananta.Navegador;
import es.mananta.PruebaIntegracion;
import es.mananta.ServidorOidcSimulado.Persona;
import es.mananta.comun.ficheros.MuestrasFicheros;
import es.mananta.comun.validacion.Identificadores;

/** Alta y gestión de entidades por el SuperAdmin y efecto de los estados en sus miembros (S08). */
class EntidadesPlataformaIT extends PruebaIntegracion {

    private static final String API = "/api/plataforma/entidades";
    private static final String NOTAS = "/api/pruebas/notas";
    private static final String IBAN = "ES9121000418450200051332";

    @Autowired
    JdbcTemplate jdbc;

    DatosPrueba datos;
    Navegador superAdmin;

    @BeforeEach
    void preparar() throws Exception {
        datos = new DatosPrueba(jdbc);
        superAdmin = new Navegador(mvc, AUTH);
        superAdmin.entrar(Persona.nueva("Sofía SuperAdmin", "superadmin"));
    }

    // --- Autorización -------------------------------------------------------------------------------

    @Test
    void sinSesionLaApiDePlataformaPideIniciarSesion() throws Exception {
        MvcResult resultado = new Navegador(mvc, AUTH).hacer(get(API));
        assertThat(resultado.getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void unaPersonaSinRolSuperadminRecibe403EnTodaLaApiDePlataforma() throws Exception {
        UUID entidad = datos.corporacion("Corporación ajena");
        Persona administrador = Persona.nueva("Admin de entidad", "hermano");
        datos.usuarioEn(administrador, entidad);
        Navegador otro = new Navegador(mvc, AUTH);
        otro.entrar(administrador);

        List<MvcResult> resultados = List.of(
                otro.hacer(get(API)),
                otro.hacer(get(API + "/" + entidad)),
                otro.hacer(get(API + "/" + entidad + "/logotipo")),
                otro.hacerConCsrf(post(API).contentType(MediaType.APPLICATION_JSON).content(alta("CORPORACION", "X"))),
                otro.hacerConCsrf(put(API + "/" + entidad).contentType(MediaType.APPLICATION_JSON)
                        .content(datosJson("Nuevo nombre", null))),
                otro.hacerConCsrf(post(API + "/" + entidad + "/estado").contentType(MediaType.APPLICATION_JSON)
                        .content(estado("SUSPENDIDA", "Prueba"))),
                otro.hacerConCsrf(multipart(HttpMethod.PUT, API + "/" + entidad + "/logotipo")
                        .file(new MockMultipartFile("fichero", "logo.png", "image/png", MuestrasFicheros.png()))));

        for (MvcResult resultado : resultados) {
            assertThat(resultado.getResponse().getStatus()).isEqualTo(403);
            assertThat(error(resultado)).isEqualTo("sin_permiso");
        }
        assertThat(jdbc.queryForObject("SELECT nombre FROM entidad WHERE id = ?", String.class, entidad))
                .isEqualTo("Corporación ajena");
        assertThat(jdbc.queryForObject("SELECT estado FROM entidad WHERE id = ?", String.class, entidad))
                .isEqualTo("ACTIVA");
    }

    // --- Alta ---------------------------------------------------------------------------------------

    @Test
    void elSuperAdminDaDeAltaUnaCorporacionConSusPerfilesYQuedaAuditado() throws Exception {
        String cif = cifAleatorio();
        MvcResult creada = superAdmin.hacerConCsrf(post(API).contentType(MediaType.APPLICATION_JSON)
                .content(alta("CORPORACION", "Corporación Los Ataos", cif, Identificadores.acreedorSepaDe(cif, "000"))));

        assertThat(creada.getResponse().getStatus()).isEqualTo(201);
        String cuerpo = creada.getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(cuerpo, "$.entidad.id"));
        assertThat((String) JsonPath.read(cuerpo, "$.entidad.estado")).isEqualTo("PRUEBA");
        // Sin fecha, 30 días de prueba.
        assertThat(LocalDate.parse(JsonPath.read(cuerpo, "$.entidad.finPrueba")))
                .isBetween(LocalDate.now().plusDays(29), LocalDate.now().plusDays(31));
        assertThat((String) JsonPath.read(cuerpo, "$.entidad.slug")).startsWith("corporacion-los-ataos");
        assertThat((String) JsonPath.read(cuerpo, "$.entidad.datos.iban")).isEqualTo(IBAN);
        assertThat((String) JsonPath.read(cuerpo, "$.entidad.datos.cif")).isEqualTo(cif);
        assertThat((List<String>) JsonPath.read(cuerpo, "$.perfiles[*].nombre"))
                .contains("Administrador", "Presidencia", "Tesorería", "Secretaría", "Hermano", "Mantenimiento del cuartel");

        // Perfiles en la base, de esa entidad.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM perfil WHERE entidad_id = ? AND tipo = 'BASE'",
                Integer.class, id)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM perfil WHERE entidad_id = ? AND tipo = 'CARGO'",
                Integer.class, id)).isPositive();
        // Matriz inicial (S12): solo los perfiles base tienen permisos; el Administrador, en los 11 módulos.
        assertThat(jdbc.queryForList("""
                SELECT p.codigo || ':' || pp.modulo || ':' || pp.nivel FROM permiso_perfil pp
                JOIN perfil p ON p.id = pp.perfil_id WHERE pp.entidad_id = ?""", String.class, id))
                .hasSize(34)
                .contains("ADMINISTRADOR:ACCESOS:EDITAR", "PRESIDENCIA:TESORERIA:VER", "TESORERIA:TESORERIA:EDITAR",
                        "SECRETARIA:CENSO:EDITAR")
                .noneMatch(fila -> fila.startsWith("HERMANO:") || fila.startsWith("PRESIDENCIA:ACCESOS"));
        // IBAN cifrado en la base.
        String ibanGuardado = jdbc.queryForObject("SELECT iban_cifrado FROM entidad WHERE id = ?", String.class, id);
        assertThat(ibanGuardado).isNotBlank().doesNotContain(IBAN);
        // Auditoría en la entidad creada, sin datos sensibles.
        Map<String, Object> auditoria = jdbc.queryForMap(
                "SELECT entidad_id, usuario_id, detalle::text AS detalle FROM auditoria WHERE accion = 'entidad.crear' "
                        + "AND recurso_id = ?", id.toString());
        assertThat(auditoria.get("entidad_id")).isEqualTo(id);
        assertThat(auditoria.get("usuario_id")).isNotNull();
        assertThat((String) auditoria.get("detalle")).contains("CORPORACION").doesNotContain(IBAN).doesNotContain(cif);
    }

    @Test
    void unaCofradiaTieneCofradeMayorYSusCargos() throws Exception {
        MvcResult creada = superAdmin.hacerConCsrf(post(API).contentType(MediaType.APPLICATION_JSON)
                .content(alta("COFRADIA", "Cofradía de la Humildad")));

        assertThat(creada.getResponse().getStatus()).isEqualTo(201);
        String cuerpo = creada.getResponse().getContentAsString();
        List<String> perfiles = JsonPath.read(cuerpo, "$.perfiles[*].nombre");
        assertThat(perfiles).contains("Cofrade Mayor", "Prioste").doesNotContain("Presidencia", "Mantenimiento del cuartel");

        UUID id = UUID.fromString(JsonPath.read(cuerpo, "$.entidad.id"));
        MvcResult ficha = superAdmin.hacer(get(API + "/" + id));
        assertThat(ficha.getResponse().getStatus()).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(ficha.getResponse().getContentAsString(), "$.perfiles[*].nombre"))
                .containsExactlyElementsOf(perfiles);
    }

    @Test
    void unaCorporacionYUnaCofradiaNuevasRecibenSusCargosYActos() throws Exception {
        UUID corporacion = UUID.fromString(JsonPath.read(crear("CORPORACION", "Corporación con actos"), "$.entidad.id"));
        UUID cofradia = UUID.fromString(JsonPath.read(crear("COFRADIA", "Cofradía con actos"), "$.entidad.id"));

        String cargos = "SELECT nombre FROM perfil WHERE entidad_id = ? AND tipo = 'CARGO' ORDER BY orden";
        assertThat(jdbc.queryForList(cargos, String.class, corporacion)).containsExactly("Vicepresidencia 1.ª",
                "Vicepresidencia 2.ª", "Ecónomo", "Responsable de figuras", "Mantenimiento del cuartel",
                "Jefe de barra", "Protocolo", "Vocal");
        assertThat(jdbc.queryForList(cargos, String.class, cofradia)).containsExactly("Vicecofrade", "Prioste",
                "Fiscal", "Hermano Mayor", "Teniente de Hermano Mayor", "Mayordomía", "Camarería", "Vocal");
        String actos = "SELECT nombre FROM tipo_acto WHERE entidad_id = ? ORDER BY orden";
        for (UUID entidad : List.of(corporacion, cofradia)) {
            assertThat(jdbc.queryForList(actos, String.class, entidad)).containsExactly("Junta ordinaria",
                    "Junta extraordinaria", "Asamblea general", "Culto", "Salida procesional", "Convivencia");
        }
        // Cada entidad tiene sus propias filas: no se comparten.
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT entidad_id) FROM tipo_acto WHERE entidad_id IN (?, ?)",
                Long.class, corporacion, cofradia)).isEqualTo(2);
        // Y sus categorías de cuota iniciales, con Adulto por defecto (S17).
        String categorias = "SELECT nombre || CASE WHEN por_defecto THEN '*' ELSE '' END FROM categoria_cuota "
                + "WHERE entidad_id = ? ORDER BY orden";
        for (UUID entidad : List.of(corporacion, cofradia)) {
            assertThat(jdbc.queryForList(categorias, String.class, entidad)).containsExactly("Adulto*", "Menor",
                    "Jubilado");
        }
    }

    @Test
    void dosEntidadesConElMismoNombreTienenDireccionesDistintas() throws Exception {
        String nombre = "Corporación repetida " + UUID.randomUUID().toString().substring(0, 6);
        String a = JsonPath.read(crear("CORPORACION", nombre), "$.entidad.slug");
        String b = JsonPath.read(crear("CORPORACION", nombre), "$.entidad.slug");
        assertThat(a).isNotEqualTo(b);
        assertThat(b).isEqualTo(a + "-2");
    }

    // --- Validaciones -------------------------------------------------------------------------------

    @Test
    void rechazaCifIbanAcreedorYColoresNoValidos() throws Exception {
        String cuerpo = """
                {"tipo": "CORPORACION", "datos": {
                  "nombre": "Corporación con errores", "cif": "G12345675", "iban": "ES0021000418450200051332",
                  "acreedorSepa": "ES00000G12345674", "colorPrimario": "#FFFF00", "colorSecundario": "azul",
                  "codigoPostal": "1450", "inicioEjercicioMes": 2, "inicioEjercicioDia": 30}}
                """;
        MvcResult resultado = superAdmin.hacerConCsrf(post(API).contentType(MediaType.APPLICATION_JSON).content(cuerpo));

        assertThat(resultado.getResponse().getStatus()).isEqualTo(422);
        assertThat(error(resultado)).isEqualTo("validacion");
        List<String> campos = JsonPath.read(resultado.getResponse().getContentAsString(), "$.campos[*].campo");
        assertThat(campos).contains("datos.cif", "datos.iban", "datos.acreedorSepa", "datos.colorPrimario",
                "datos.colorSecundario", "datos.codigoPostal", "datos.inicioEjercicioExiste");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM entidad WHERE nombre = 'Corporación con errores'",
                Integer.class)).isZero();
    }

    @Test
    void elAcreedorSepaTieneQueSerDelCifDeLaEntidad() throws Exception {
        String cif = cifAleatorio();
        String otro = cifAleatorio();
        MvcResult resultado = superAdmin.hacerConCsrf(post(API).contentType(MediaType.APPLICATION_JSON)
                .content(alta("CORPORACION", "Acreedor ajeno", cif, Identificadores.acreedorSepaDe(otro, "000"))));

        assertThat(resultado.getResponse().getStatus()).isEqualTo(422);
        assertThat((List<String>) JsonPath.read(resultado.getResponse().getContentAsString(), "$.campos[*].campo"))
                .containsExactly("datos.acreedorCoincideConCif");
    }

    @Test
    void elCifNoSePuedeRepetirEntreEntidades() throws Exception {
        String cif = cifAleatorio();
        crear("CORPORACION", "Primera", cif);

        MvcResult repetida = superAdmin.hacerConCsrf(post(API).contentType(MediaType.APPLICATION_JSON)
                .content(alta("COFRADIA", "Segunda", cif, null)));

        assertThat(repetida.getResponse().getStatus()).isEqualTo(409);
        assertThat(error(repetida)).isEqualTo("conflicto");
    }

    // --- Edición y listado --------------------------------------------------------------------------

    @Test
    void editarCambiaLosDatosPeroNoElTipoYAuditaSoloLosNombresDeCampo() throws Exception {
        UUID id = UUID.fromString(JsonPath.read(crear("COFRADIA", "Cofradía para editar"), "$.entidad.id"));

        MvcResult editada = superAdmin.hacerConCsrf(put(API + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(datosJson("Cofradía editada", "ES6000491500051234567892")));

        assertThat(editada.getResponse().getStatus()).isEqualTo(200);
        String cuerpo = editada.getResponse().getContentAsString();
        assertThat((String) JsonPath.read(cuerpo, "$.entidad.datos.nombre")).isEqualTo("Cofradía editada");
        assertThat((String) JsonPath.read(cuerpo, "$.entidad.tipo")).isEqualTo("COFRADIA");
        String detalle = jdbc.queryForObject("SELECT detalle::text FROM auditoria WHERE accion = 'entidad.modificar' "
                + "AND recurso_id = ?", String.class, id.toString());
        assertThat(detalle).contains("nombre").contains("iban").doesNotContain("ES6000491500051234567892");
    }

    @Test
    void unaEntidadInexistenteResponde404() throws Exception {
        UUID inventada = UUID.randomUUID();
        assertThat(superAdmin.hacer(get(API + "/" + inventada)).getResponse().getStatus()).isEqualTo(404);
        assertThat(superAdmin.hacerConCsrf(put(API + "/" + inventada).contentType(MediaType.APPLICATION_JSON)
                .content(datosJson("X", null))).getResponse().getStatus()).isEqualTo(404);
        assertThat(superAdmin.hacerConCsrf(post(API + "/" + inventada + "/estado")
                .contentType(MediaType.APPLICATION_JSON).content(estado("ACTIVA", "Alta")))
                .getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void elListadoBuscaFiltraYPagina() throws Exception {
        String marca = "Buscable" + UUID.randomUUID().toString().substring(0, 6);
        crear("CORPORACION", "Corporación " + marca + " uno");
        crear("CORPORACION", "Corporación " + marca + " dos");
        crear("COFRADIA", "Cofradía " + marca);

        String todas = superAdmin.hacer(get(API).param("texto", marca.toLowerCase())).getResponse().getContentAsString();
        assertThat((Integer) JsonPath.read(todas, "$.total")).isEqualTo(3);

        String cofradias = superAdmin.hacer(get(API).param("texto", marca).param("tipo", "COFRADIA"))
                .getResponse().getContentAsString();
        assertThat((List<String>) JsonPath.read(cofradias, "$.elementos[*].nombre")).containsExactly("Cofradía " + marca);

        String pagina = superAdmin.hacer(get(API).param("texto", marca).param("tamano", "2").param("pagina", "1"))
                .getResponse().getContentAsString();
        assertThat((List<?>) JsonPath.read(pagina, "$.elementos")).hasSize(1);
        assertThat((Integer) JsonPath.read(pagina, "$.total")).isEqualTo(3);

        assertThat(superAdmin.hacer(get(API).param("tamano", "500")).getResponse().getStatus()).isEqualTo(422);
        // Los comodines del texto se buscan tal cual.
        String comodin = superAdmin.hacer(get(API).param("texto", "%")).getResponse().getContentAsString();
        assertThat((Integer) JsonPath.read(comodin, "$.total")).isZero();
    }

    // --- Estados ------------------------------------------------------------------------------------

    @Test
    void cambiarDeEstadoExigeMotivoYQuedaAuditado() throws Exception {
        UUID id = UUID.fromString(JsonPath.read(crear("CORPORACION", "Corporación para estado"), "$.entidad.id"));

        MvcResult sinMotivo = cambiarEstado(id, "ACTIVA", " ");
        assertThat(sinMotivo.getResponse().getStatus()).isEqualTo(422);

        MvcResult activa = cambiarEstado(id, "ACTIVA", "Ha pagado la primera mensualidad");
        assertThat(activa.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(activa.getResponse().getContentAsString(), "$.entidad.estado")).isEqualTo("ACTIVA");
        assertThat((String) JsonPath.read(activa.getResponse().getContentAsString(), "$.entidad.motivoEstado"))
                .isEqualTo("Ha pagado la primera mensualidad");
        String detalle = jdbc.queryForObject("SELECT detalle::text FROM auditoria WHERE accion = 'entidad.cambiar_estado' "
                + "AND recurso_id = ?", String.class, id.toString());
        assertThat(detalle).contains("PRUEBA").contains("ACTIVA").contains("primera mensualidad");
    }

    @Test
    void suspendidaImpideEntrarASusMiembrosEnLecturaYEscritura() throws Exception {
        UUID id = UUID.fromString(JsonPath.read(crear("CORPORACION", "Corporación a suspender"), "$.entidad.id"));
        Navegador hermano = miembro(id);
        assertThat(hermano.hacer(get(NOTAS)).getResponse().getStatus()).isEqualTo(200);

        assertThat(cambiarEstado(id, "SUSPENDIDA", "Impago").getResponse().getStatus()).isEqualTo(200);

        MvcResult lectura = hermano.hacer(get(NOTAS));
        assertThat(lectura.getResponse().getStatus()).isEqualTo(403);
        assertThat(error(lectura)).isEqualTo("entidad_suspendida");
        MvcResult escritura = hermano.hacerConCsrf(post(NOTAS).contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\": \"no\"}"));
        assertThat(escritura.getResponse().getStatus()).isEqualTo(403);
        assertThat(error(escritura)).isEqualTo("entidad_suspendida");

        // Al reactivarla, vuelven a entrar.
        cambiarEstado(id, "ACTIVA", "Pagado");
        assertThat(hermano.hacer(get(NOTAS)).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void soloLecturaDejaLeerPeroRechazaTodaEscrituraCon409() throws Exception {
        UUID id = UUID.fromString(JsonPath.read(crear("COFRADIA", "Cofradía en solo lectura"), "$.entidad.id"));
        Navegador hermano = miembro(id);
        MvcResult creada = hermano.hacerConCsrf(post(NOTAS).contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\": \"antes\"}"));
        assertThat(creada.getResponse().getStatus()).isEqualTo(201);
        String nota = JsonPath.read(creada.getResponse().getContentAsString(), "$.id");

        assertThat(cambiarEstado(id, "SOLO_LECTURA", "Fin del periodo de prueba").getResponse().getStatus())
                .isEqualTo(200);

        assertThat(hermano.hacer(get(NOTAS)).getResponse().getStatus()).isEqualTo(200);
        assertThat(hermano.hacer(get(NOTAS + "/" + nota)).getResponse().getStatus()).isEqualTo(200);
        assertThat(hermano.hacer(get("/api/yo")).getResponse().getStatus()).isEqualTo(200);
        for (MvcResult escritura : List.of(
                hermano.hacerConCsrf(post(NOTAS).contentType(MediaType.APPLICATION_JSON).content("{\"texto\": \"x\"}")),
                hermano.hacerConCsrf(put(NOTAS + "/" + nota).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"texto\": \"x\"}")),
                hermano.hacerConCsrf(delete(NOTAS + "/" + nota)))) {
            assertThat(escritura.getResponse().getStatus()).isEqualTo(409);
            assertThat(error(escritura)).isEqualTo("entidad_solo_lectura");
        }
        assertThat(jdbc.queryForObject("SELECT texto FROM nota_prueba WHERE id = ?::uuid", String.class, nota))
                .isEqualTo("antes");
    }

    @Test
    void elSuperAdminGestionaLaPlataformaAunqueSuEntidadActivaEsteSuspendidaOEnSoloLectura() throws Exception {
        Persona sofia = Persona.nueva("SuperAdmin con entidad", "superadmin");
        UUID propia = datos.corporacion("Corporación del SuperAdmin");
        datos.usuarioEn(sofia, propia);
        Navegador conEntidad = new Navegador(mvc, AUTH);
        conEntidad.entrar(sofia);
        datos.estadoEntidad(propia, "SOLO_LECTURA");

        MvcResult alta = conEntidad.hacerConCsrf(post(API).contentType(MediaType.APPLICATION_JSON)
                .content(alta("CORPORACION", "Alta desde solo lectura")));
        assertThat(alta.getResponse().getStatus()).isEqualTo(201);

        datos.estadoEntidad(propia, "SUSPENDIDA");
        assertThat(conEntidad.hacer(get(API)).getResponse().getStatus()).isEqualTo(200);
        assertThat(conEntidad.hacer(get(NOTAS)).getResponse().getStatus()).isEqualTo(403);
    }

    // --- Logotipo -----------------------------------------------------------------------------------

    @Test
    void subirYVerElLogotipoYReemplazarloBorraElAnterior() throws Exception {
        UUID id = UUID.fromString(JsonPath.read(crear("CORPORACION", "Corporación con logotipo"), "$.entidad.id"));
        assertThat(superAdmin.hacer(get(API + "/" + id + "/logotipo")).getResponse().getStatus()).isEqualTo(404);

        MvcResult primera = subirLogotipo(id, "logo.png", MuestrasFicheros.png());
        assertThat(primera.getResponse().getStatus()).isEqualTo(200);
        String primero = JsonPath.read(primera.getResponse().getContentAsString(), "$.entidad.logoFicheroId");

        MvcResult imagen = superAdmin.hacer(get(API + "/" + id + "/logotipo"));
        assertThat(imagen.getResponse().getStatus()).isEqualTo(200);
        assertThat(imagen.getResponse().getContentType()).isEqualTo("image/png");
        assertThat(imagen.getResponse().getContentAsByteArray()).isEqualTo(MuestrasFicheros.png());

        MvcResult segunda = subirLogotipo(id, "otro.png", MuestrasFicheros.png());
        String segundo = JsonPath.read(segunda.getResponse().getContentAsString(), "$.entidad.logoFicheroId");
        assertThat(segundo).isNotEqualTo(primero);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fichero WHERE id = ?::uuid", Integer.class, primero))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT entidad_id FROM fichero WHERE id = ?::uuid", UUID.class, segundo))
                .isEqualTo(id);
    }

    @Test
    void elLogotipoTieneQueSerUnaImagen() throws Exception {
        UUID id = UUID.fromString(JsonPath.read(crear("CORPORACION", "Corporación sin imagen"), "$.entidad.id"));

        MvcResult pdf = subirLogotipo(id, "logo.pdf", MuestrasFicheros.pdf());

        assertThat(pdf.getResponse().getStatus()).isEqualTo(422);
        assertThat(error(pdf)).isEqualTo("tipo_fichero_no_permitido");
        assertThat(jdbc.queryForObject("SELECT logo_fichero_id FROM entidad WHERE id = ?", UUID.class, id)).isNull();
    }

    // --- Utilidades ---------------------------------------------------------------------------------

    private Navegador miembro(UUID entidad) throws Exception {
        Persona persona = Persona.nueva("Hermano de prueba", "hermano");
        datos.usuarioEn(persona, entidad);
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(persona);
        return navegador;
    }

    private String crear(String tipo, String nombre) throws Exception {
        return crear(tipo, nombre, null);
    }

    private String crear(String tipo, String nombre, String cif) throws Exception {
        MvcResult resultado = superAdmin.hacerConCsrf(post(API).contentType(MediaType.APPLICATION_JSON)
                .content(alta(tipo, nombre, cif, null)));
        assertThat(resultado.getResponse().getStatus()).isEqualTo(201);
        return resultado.getResponse().getContentAsString();
    }

    private MvcResult cambiarEstado(UUID id, String estado, String motivo) throws Exception {
        return superAdmin.hacerConCsrf(post(API + "/" + id + "/estado").contentType(MediaType.APPLICATION_JSON)
                .content(estado(estado, motivo)));
    }

    private MvcResult subirLogotipo(UUID id, String nombre, byte[] contenido) throws Exception {
        return superAdmin.hacerConCsrf(multipart(HttpMethod.PUT, API + "/" + id + "/logotipo")
                .file(new MockMultipartFile("fichero", nombre, "application/octet-stream", contenido)));
    }

    private static String alta(String tipo, String nombre) {
        return alta(tipo, nombre, null, null);
    }

    private static String alta(String tipo, String nombre, String cif, String acreedor) {
        return """
                {"tipo": "%s", "datos": {"nombre": "%s", "cif": %s, "acreedorSepa": %s, "iban": "%s",
                  "localidad": "Puente Genil", "provincia": "Córdoba", "codigoPostal": "14500",
                  "colorPrimario": "#1F4E79", "inicioEjercicioMes": 9, "inicioEjercicioDia": 1}}
                """.formatted(tipo, nombre, texto(cif), texto(acreedor), IBAN);
    }

    private static String datosJson(String nombre, String iban) {
        return """
                {"nombre": "%s", "iban": %s, "localidad": "Puente Genil"}
                """.formatted(nombre, texto(iban));
    }

    private static String estado(String estado, String motivo) {
        return """
                {"estado": "%s", "motivo": "%s"}
                """.formatted(estado, motivo);
    }

    private static String texto(String valor) {
        return valor == null ? "null" : "\"" + valor + "\"";
    }

    private static String error(MvcResult resultado) throws Exception {
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.error");
    }

    /** CIF de asociación inventado con su dígito de control, distinto en cada llamada. */
    private static String cifAleatorio() {
        String digitos = String.format("%07d", ThreadLocalRandom.current().nextInt(10_000_000));
        int suma = 0;
        for (int i = 0; i < 7; i++) {
            int d = digitos.charAt(i) - '0';
            suma += i % 2 == 0 ? (d * 2) / 10 + (d * 2) % 10 : d;
        }
        return "G" + digitos + (10 - suma % 10) % 10;
    }
}

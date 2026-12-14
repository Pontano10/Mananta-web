package es.mananta.entidad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;
import es.mananta.comun.ficheros.MuestrasFicheros;

/** Configuración de la entidad por su Administrador y módulos opcionales (S10). */
class ConfiguracionEntidadIT extends PruebaAccesoCruzado {

    private static final String API = "/api/entidad/configuracion";
    private static final String RESERVAS = "/api/reservas/prueba";
    private static final String IBAN = "ES9121000418450200051332";

    private String cifA;

    @BeforeEach
    void administradores() {
        // Las personas de A y B del kit son el Administrador de su entidad.
        datos.perfil(usuarioDe(deA), entidadA, "ADMINISTRADOR");
        datos.perfil(usuarioDe(deB), entidadB, "ADMINISTRADOR");
        cifA = cifAleatorio();
        jdbc.update("UPDATE entidad SET cif = ? WHERE id = ?", cifA, entidadA);
    }

    // --- Autorización ---------------------------------------------------------------------------

    @Test
    void elAdministradorVeLaConfiguracionDeSuEntidad() throws Exception {
        MvcResult resultado = deA.hacer(get(API));

        assertThat(resultado.getResponse().getStatus()).isEqualTo(200);
        String cuerpo = resultado.getResponse().getContentAsString();
        assertThat((String) JsonPath.read(cuerpo, "$.nombre")).isEqualTo("Corporación A de prueba");
        assertThat((String) JsonPath.read(cuerpo, "$.cif")).isEqualTo(cifA);
        assertThat((List<String>) JsonPath.read(cuerpo, "$.modulos[*].modulo"))
                .containsExactly("RESERVAS", "DONATIVOS", "FACTURACION");
        assertThat((List<Boolean>) JsonPath.read(cuerpo, "$.modulos[*].activo")).containsOnly(false);
    }

    @Test
    void tesoreriaSecretariaYHermanoNoVenNiEditanLaConfiguracion() throws Exception {
        for (String perfil : new String[] {"TESORERIA", "SECRETARIA", null}) {
            Navegador otro = personaDeA(perfil);

            assertThat(otro.hacer(get(API)).getResponse().getStatus()).as("GET con " + perfil).isEqualTo(403);
            MvcResult edicion = otro.hacerConCsrf(put(API).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"localidad\": \"Intrusa\"}"));
            assertThat(edicion.getResponse().getStatus()).as("PUT con " + perfil).isEqualTo(403);
            assertThat(error(edicion)).isEqualTo("sin_permiso");
            MvcResult modulo = otro.hacerConCsrf(put(API + "/modulos/RESERVAS")
                    .contentType(MediaType.APPLICATION_JSON).content("{\"activo\": true}"));
            assertThat(modulo.getResponse().getStatus()).as("módulo con " + perfil).isEqualTo(403);
        }
        assertThat(jdbc.queryForObject("SELECT localidad FROM entidad WHERE id = ?", String.class, entidadA))
                .isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM entidad_modulo WHERE entidad_id = ?", Long.class,
                entidadA)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM auditoria WHERE entidad_id = ? AND resultado = 'DENEGADO'", Long.class,
                entidadA)).isPositive();
    }

    @Test
    void soloElAdministradorRecibePermisosEnApiYo() throws Exception {
        assertThat((List<String>) JsonPath.read(deA.hacer(get("/api/yo")).getResponse().getContentAsString(),
                "$.permisos")).containsExactly("ACCESOS:EDITAR", "CONFIGURACION:EDITAR");
        assertThat((List<String>) JsonPath.read(personaDeA("TESORERIA").hacer(get("/api/yo")).getResponse()
                .getContentAsString(), "$.permisos")).isEmpty();
    }

    // --- Edición ---------------------------------------------------------------------------------

    @Test
    void elAdministradorCambiaSusDatosPeroNoElTipoNiElNombreNiElCif() throws Exception {
        MvcResult resultado = deA.hacerConCsrf(put(API).contentType(MediaType.APPLICATION_JSON).content("""
                {"tipo": "COFRADIA", "nombre": "Otro nombre", "cif": "G00000000",
                 "localidad": "Puente Genil", "codigoPostal": "14500", "emailRespuesta": "secretaria@ejemplo.org",
                 "colorPrimario": "#1d3b6b", "inicioEjercicioMes": 9, "inicioEjercicioDia": 1}"""));

        assertThat(resultado.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> fila = jdbc.queryForMap(
                "SELECT tipo, nombre, cif, localidad, email_respuesta, color_primario, inicio_ejercicio_mes "
                        + "FROM entidad WHERE id = ?", entidadA);
        assertThat(fila.get("tipo")).isEqualTo("CORPORACION");
        assertThat(fila.get("nombre")).isEqualTo("Corporación A de prueba");
        assertThat(fila.get("cif")).isEqualTo(cifA);
        assertThat(fila.get("localidad")).isEqualTo("Puente Genil");
        assertThat(fila.get("email_respuesta")).isEqualTo("secretaria@ejemplo.org");
        assertThat(fila.get("color_primario")).isEqualTo("#1D3B6B");
        assertThat(((Number) fila.get("inicio_ejercicio_mes")).intValue()).isEqualTo(9);

        String detalle = jdbc.queryForObject("SELECT detalle::text FROM auditoria WHERE entidad_id = ? "
                + "AND accion = 'entidad.configurar'", String.class, entidadA);
        assertThat(detalle).contains("localidad").contains("emailRespuesta").doesNotContain("Puente Genil");
    }

    @Test
    void elIbanNuncaVuelveEnClaroYSoloCambiaSiSeEscribe() throws Exception {
        MvcResult guardado = deA.hacerConCsrf(put(API).contentType(MediaType.APPLICATION_JSON)
                .content("{\"iban\": \"" + IBAN + "\"}"));
        assertThat(guardado.getResponse().getStatus()).isEqualTo(200);
        assertThat(guardado.getResponse().getContentAsString()).doesNotContain(IBAN);
        assertThat((String) JsonPath.read(guardado.getResponse().getContentAsString(), "$.ibanFinal"))
                .isEqualTo("1332");
        assertThat(jdbc.queryForObject("SELECT iban_cifrado FROM entidad WHERE id = ?", String.class, entidadA))
                .isNotNull().doesNotContain(IBAN);

        // Guardar sin IBAN lo deja como estaba; quitarIban lo borra.
        deA.hacerConCsrf(put(API).contentType(MediaType.APPLICATION_JSON).content("{\"localidad\": \"Lucena\"}"));
        assertThat((String) JsonPath.read(deA.hacer(get(API)).getResponse().getContentAsString(), "$.ibanFinal"))
                .isEqualTo("1332");
        deA.hacerConCsrf(put(API).contentType(MediaType.APPLICATION_JSON).content("{\"quitarIban\": true}"));
        assertThat(jdbc.queryForObject("SELECT iban_cifrado FROM entidad WHERE id = ?", String.class, entidadA))
                .isNull();
        String auditoria = jdbc.queryForObject("SELECT string_agg(detalle::text, ' ') FROM auditoria "
                + "WHERE entidad_id = ? AND accion = 'entidad.configurar'", String.class, entidadA);
        assertThat(auditoria).contains("iban").doesNotContain(IBAN);
    }

    @Test
    void elAcreedorSepaTieneQueLlevarElCifDeLaEntidad() throws Exception {
        MvcResult resultado = deA.hacerConCsrf(put(API).contentType(MediaType.APPLICATION_JSON)
                .content("{\"acreedorSepa\": \"" + acreedorDe(cifAleatorioDistintoDe(cifA)) + "\"}"));

        assertThat(resultado.getResponse().getStatus()).isEqualTo(422);
        assertThat((List<String>) JsonPath.read(resultado.getResponse().getContentAsString(), "$.campos[*].campo"))
                .containsExactly("acreedorSepa");

        MvcResult bueno = deA.hacerConCsrf(put(API).contentType(MediaType.APPLICATION_JSON)
                .content("{\"acreedorSepa\": \"" + acreedorDe(cifA) + "\"}"));
        assertThat(bueno.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void unColorIlegibleSeRechaza() throws Exception {
        MvcResult resultado = deA.hacerConCsrf(put(API).contentType(MediaType.APPLICATION_JSON)
                .content("{\"colorPrimario\": \"#FFFF00\"}"));

        assertThat(resultado.getResponse().getStatus()).isEqualTo(422);
    }

    // --- Imagen y /api/yo -----------------------------------------------------------------------

    @Test
    void elLogotipoYLosColoresLleganAApiYo() throws Exception {
        deA.hacerConCsrf(put(API).contentType(MediaType.APPLICATION_JSON)
                .content("{\"colorPrimario\": \"#1D3B6B\", \"colorSecundario\": \"#6B1D2E\"}"));
        MvcResult subida = subirLogotipo(deA, "logo.png", MuestrasFicheros.png());
        assertThat(subida.getResponse().getStatus()).isEqualTo(200);

        String yo = deA.hacer(get("/api/yo")).getResponse().getContentAsString();
        assertThat((String) JsonPath.read(yo, "$.entidadActiva.colorPrimario")).isEqualTo("#1D3B6B");
        assertThat((String) JsonPath.read(yo, "$.entidadActiva.colorSecundario")).isEqualTo("#6B1D2E");
        String logoUrl = JsonPath.read(yo, "$.entidadActiva.logoUrl");
        assertThat(logoUrl).startsWith("/api/entidad/logotipo?v=");

        // Cualquier persona de la entidad ve el logotipo (está en la cabecera).
        MvcResult imagen = personaDeA(null).hacer(get(logoUrl));
        assertThat(imagen.getResponse().getStatus()).isEqualTo(200);
        assertThat(imagen.getResponse().getContentAsByteArray()).isEqualTo(MuestrasFicheros.png());

        // Al cambiar el logotipo cambia la dirección y el anterior deja de estar.
        subirLogotipo(deA, "otro.webp", MuestrasFicheros.webp());
        String nuevaUrl = JsonPath.read(deA.hacer(get("/api/yo")).getResponse().getContentAsString(),
                "$.entidadActiva.logoUrl");
        assertThat(nuevaUrl).isNotEqualTo(logoUrl);

        MvcResult quitado = deA.hacerConCsrf(delete(API + "/logotipo"));
        assertThat(quitado.getResponse().getStatus()).isEqualTo(200);
        assertThat(deA.hacer(get("/api/entidad/logotipo")).getResponse().getStatus()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE entidad_id = ? "
                + "AND accion IN ('entidad.logotipo', 'entidad.quitar_logotipo')", Long.class, entidadA))
                .isEqualTo(3);
    }

    @Test
    void elLogotipoNoAdmiteSvgNiOtrosTipos() throws Exception {
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>".getBytes();

        MvcResult resultado = subirLogotipo(deA, "logo.svg", svg);

        assertThat(resultado.getResponse().getStatus()).isEqualTo(422);
        assertThat(error(resultado)).isEqualTo("tipo_fichero_no_permitido");
        assertThat(error(subirLogotipo(deA, "logo.pdf", MuestrasFicheros.pdf()))).isEqualTo("tipo_fichero_no_permitido");
    }

    // --- Módulos opcionales -----------------------------------------------------------------------

    @Test
    void unModuloDesactivadoResponde404YActivarloLoHaceAparecer() throws Exception {
        MvcResult apagado = deA.hacer(get(RESERVAS));
        assertThat(apagado.getResponse().getStatus()).isEqualTo(404);
        assertThat(error(apagado)).isEqualTo("no_encontrado");
        assertThat((List<String>) JsonPath.read(deA.hacer(get("/api/yo")).getResponse().getContentAsString(),
                "$.modulos")).isEmpty();

        MvcResult activar = cambiarModulo(deA, "RESERVAS", true);
        assertThat(activar.getResponse().getStatus()).isEqualTo(200);

        assertThat(deA.hacer(get(RESERVAS)).getResponse().getStatus()).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(deA.hacer(get("/api/yo")).getResponse().getContentAsString(),
                "$.modulos")).containsExactly("RESERVAS");
        assertThat(jdbc.queryForObject("SELECT detalle::text FROM auditoria WHERE entidad_id = ? "
                + "AND accion = 'entidad.modulo'", String.class, entidadA)).contains("RESERVAS");

        cambiarModulo(deA, "RESERVAS", false);
        assertThat(deA.hacer(get(RESERVAS)).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void unModuloDesactivadoResponde404AunqueNoSeTengaPermiso() throws Exception {
        // Sin el módulo, ni siquiera un 403 revela que existe.
        assertThat(personaDeA("TESORERIA").hacer(get(RESERVAS)).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void unModuloQueNoExisteSeRechaza() throws Exception {
        assertThat(cambiarModulo(deA, "TESORERIA", true).getResponse().getStatus()).isEqualTo(400);
    }

    // --- Acceso cruzado ---------------------------------------------------------------------------

    @Test
    void elAdministradorDeANoLeeNiCambiaLaConfiguracionDeB() throws Exception {
        jdbc.update("UPDATE entidad SET localidad = 'Localidad de B', telefono = '957000000' WHERE id = ?", entidadB);

        String deLaA = deA.hacer(get(API)).getResponse().getContentAsString();
        assertThat(deLaA).doesNotContain("Localidad de B").doesNotContain("957000000")
                .doesNotContain(entidadB.toString()).doesNotContain("Cofradía B");

        deA.hacerConCsrf(put(API).contentType(MediaType.APPLICATION_JSON).content("{\"localidad\": \"Cambio de A\"}"));
        cambiarModulo(deA, "DONATIVOS", true);
        subirLogotipo(deA, "logo.png", MuestrasFicheros.png());

        assertThat(jdbc.queryForObject("SELECT localidad FROM entidad WHERE id = ?", String.class, entidadB))
                .isEqualTo("Localidad de B");
        assertThat(jdbc.queryForObject("SELECT logo_fichero_id FROM entidad WHERE id = ?", UUID.class, entidadB))
                .isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM entidad_modulo WHERE entidad_id = ?", Long.class,
                entidadB)).isZero();
        assertThat(deB.hacer(get("/api/entidad/logotipo")).getResponse().getStatus()).isEqualTo(404);
        assertThat((List<String>) JsonPath.read(deB.hacer(get("/api/yo")).getResponse().getContentAsString(),
                "$.modulos")).isEmpty();
        String deLaB = deB.hacer(get(API)).getResponse().getContentAsString();
        assertThat(deLaB).contains("Localidad de B").doesNotContain("Cambio de A");
    }

    @Test
    void sinEntidadActivaLaConfiguracionPideElegirla() throws Exception {
        Persona variasEntidades = Persona.nueva("Persona de dos entidades", "hermano");
        UUID usuario = datos.usuarioEn(variasEntidades, entidadA, entidadB);
        datos.perfil(usuario, entidadA, "ADMINISTRADOR");
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(variasEntidades);

        MvcResult resultado = navegador.hacer(get(API));

        assertThat(resultado.getResponse().getStatus()).isEqualTo(409);
        assertThat(error(resultado)).isEqualTo("sin_entidad_activa");
    }

    @Test
    void alCambiarDeEntidadLosPermisosYLaImagenSonLosDeLaNueva() throws Exception {
        Persona variasEntidades = Persona.nueva("Administradora de A, hermana en B", "hermano");
        UUID usuario = datos.usuarioEn(variasEntidades, entidadA, entidadB);
        datos.perfil(usuario, entidadA, "ADMINISTRADOR");
        jdbc.update("UPDATE entidad SET color_primario = '#1D3B6B' WHERE id = ?", entidadA);
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(variasEntidades);

        String enA = cambiarEntidad(navegador, entidadA);
        assertThat((List<String>) JsonPath.read(enA, "$.permisos")).contains("CONFIGURACION:EDITAR");
        assertThat((String) JsonPath.read(enA, "$.entidadActiva.colorPrimario")).isEqualTo("#1D3B6B");
        assertThat(navegador.hacer(get(API)).getResponse().getStatus()).isEqualTo(200);

        String enB = cambiarEntidad(navegador, entidadB);
        assertThat((List<String>) JsonPath.read(enB, "$.permisos")).isEmpty();
        assertThat(enB).doesNotContain("#1D3B6B");
        assertThat(navegador.hacer(get(API)).getResponse().getStatus()).isEqualTo(403);
    }

    // --- Utilidades -------------------------------------------------------------------------------

    private Navegador personaDeA(String perfil) throws Exception {
        Persona persona = Persona.nueva("Persona de A con " + perfil, "hermano");
        UUID usuario = datos.usuarioEn(persona, entidadA);
        if (perfil != null) {
            datos.perfil(usuario, entidadA, perfil);
        }
        return entrar(persona, entidadA);
    }

    private UUID usuarioDe(Navegador navegador) {
        try {
            String id = JsonPath.read(navegador.hacer(get("/api/yo")).getResponse().getContentAsString(),
                    "$.usuario.id");
            return UUID.fromString(id);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static MvcResult subirLogotipo(Navegador navegador, String nombre, byte[] contenido) throws Exception {
        return navegador.hacerConCsrf(multipart(HttpMethod.PUT, API + "/logotipo")
                .file(new MockMultipartFile("fichero", nombre, "application/octet-stream", contenido)));
    }

    private static MvcResult cambiarModulo(Navegador navegador, String modulo, boolean activo) throws Exception {
        return navegador.hacerConCsrf(put(API + "/modulos/" + modulo).contentType(MediaType.APPLICATION_JSON)
                .content("{\"activo\": " + activo + "}"));
    }

    private static String cambiarEntidad(Navegador navegador, UUID entidad) throws Exception {
        MvcResult resultado = navegador.hacerConCsrf(put("/api/yo/entidad-activa")
                .contentType(MediaType.APPLICATION_JSON).content("{\"entidadId\": \"" + entidad + "\"}"));
        assertThat(resultado.getResponse().getStatus()).isEqualTo(200);
        return resultado.getResponse().getContentAsString();
    }

    private static String error(MvcResult resultado) throws Exception {
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.error");
    }

    /** CIF de asociación inventado con su dígito de control. */
    private static String cifAleatorio() {
        String digitos = String.format("%07d", ThreadLocalRandom.current().nextInt(10_000_000));
        int suma = 0;
        for (int i = 0; i < 7; i++) {
            int d = digitos.charAt(i) - '0';
            suma += i % 2 == 0 ? (d * 2) / 10 + (d * 2) % 10 : d;
        }
        return "G" + digitos + (10 - suma % 10) % 10;
    }

    private static String cifAleatorioDistintoDe(String cif) {
        String otro;
        do {
            otro = cifAleatorio();
        } while (otro.equals(cif));
        return otro;
    }

    private static String acreedorDe(String cif) {
        return es.mananta.comun.validacion.Identificadores.acreedorSepaDe(cif, "000");
    }
}

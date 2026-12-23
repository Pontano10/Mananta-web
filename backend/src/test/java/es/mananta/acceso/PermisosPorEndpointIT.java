package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;
import es.mananta.comun.seguridad.InterceptorPermisos;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.comun.seguridad.SinSesion;
import es.mananta.comun.seguridad.SoloSesion;
import es.mananta.comun.seguridad.SoloSuperAdmin;

/**
 * Matriz automática perfil × endpoint (S14). Recorre <b>todas</b> las rutas {@code /api/**} registradas
 * en Spring y comprueba que la autorización responde según su declaración. Solo mira la autorización:
 * con permiso, cualquier respuesta distinta de {@code 401}, {@code 403 sin_permiso} y {@code 409
 * sin_entidad_activa} es válida (un {@code 400} o un {@code 404} por los datos de relleno, también).
 *
 * <p>Un endpoint nuevo queda cubierto solo, sin tocar esta prueba.
 */
class PermisosPorEndpointIT extends PruebaAccesoCruzado {

    private static final String SIN_PERMISO = "sin_permiso";

    /** Endpoint de prueba sin declaración (segunda barrera); se excluye del recorrido. */
    private static final String RUTA_SIN_DECLARACION = "/api/pruebas/sin-declaracion";

    /** Controlador de prueba que lanza errores a propósito (incluido un 403) para probar su formato. */
    private static final String RUTAS_ERRORES_DE_PRUEBA = "/api/prueba/errores/";

    private static final List<String> PERFILES_BASE =
            List.of("ADMINISTRADOR", "PRESIDENCIA", "TESORERIA", "SECRETARIA", "HERMANO");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping rutas;

    private List<Endpoint> endpoints;

    @BeforeEach
    void modulosOpcionalesActivos() {
        // Con un módulo opcional apagado su API da 404 antes de mirar permisos (S10): aquí se encienden.
        for (String modulo : List.of("RESERVAS", "DONATIVOS", "FACTURACION")) {
            jdbc.update("INSERT INTO entidad_modulo (id, entidad_id, modulo, activo) VALUES (?, ?, ?, true)",
                    UUID.randomUUID(), entidadA, modulo);
        }
        endpoints = endpoints();
    }

    @Test
    void hayEndpointsDeCadaDeclaracion() {
        Set<String> tipos = endpoints.stream().map(e -> e.declaracion().getSimpleName()).collect(Collectors.toSet());
        assertThat(tipos).containsExactlyInAnyOrder("RequierePermiso", "SoloSuperAdmin", "SoloSesion", "SinSesion");
        assertThat(endpoints).as("toda ruta de la API declara exactamente un permiso")
                .allSatisfy(e -> assertThat(e.declaracion()).isNotNull());
    }

    @Test
    void unEndpointSinDeclaracionQuedaCerradoInclusoParaElAdministrador() throws Exception {
        datos.perfil(usuarioDe(deA), entidadA, "ADMINISTRADOR");

        MvcResult resultado = deA.hacer(get(RUTA_SIN_DECLARACION));

        assertThat(resultado.getResponse().getStatus()).isEqualTo(403);
        assertThat(error(resultado)).isEqualTo(SIN_PERMISO);
        assertThat(resultado.getResponse().getContentAsString()).doesNotContain("no debería verse");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM auditoria WHERE entidad_id = ? AND resultado = 'DENEGADO'
                AND detalle->>'ruta' = ?""", Long.class, entidadA, RUTA_SIN_DECLARACION)).isEqualTo(1);
    }

    /**
     * Endpoints que, además de su {@code @RequierePermiso}, exigen un permiso de otro módulo en el servicio (E10:
     * copiar datos del censo desde Donativos exige ver el censo).
     */
    private static final Map<String, String> PERMISOS_ADICIONALES = Map.of(
            "GET /api/donativos/hermanos", "CENSO:VER",
            "POST /api/donativos/donantes/desde-hermano/{hermanoId}", "CENSO:VER",
            // Suprimir los datos de un hermano no se deshace: además, CONFIGURACION:EDITAR (S44).
            "GET /api/censo/hermanos/{id}/supresion", "CONFIGURACION:EDITAR",
            "POST /api/censo/hermanos/{id}/supresion", "CONFIGURACION:EDITAR");

    @Test
    void cadaEndpointConPermisoExigeExactamenteSuNivel() throws Exception {
        List<String> fallos = new ArrayList<>();
        Navegador sinPermisos = deA; // hermano sin perfiles: ningún permiso
        for (Endpoint endpoint : conPermiso()) {
            RequierePermiso requisito = endpoint.requisito();
            String exacto = requisito.nivel().de(requisito.modulo());

            esperarSinPermiso(fallos, endpoint, "sin permisos", hacer(sinPermisos, endpoint));
            // Algunos endpoints exigen además un permiso de otro módulo (comprobado en el servicio).
            String adicional = PERMISOS_ADICIONALES.get(endpoint.metodo().name() + " " + endpoint.ruta());
            esperarAutorizado(fallos, endpoint, "con " + exacto, hacer(personaCon(exacto, adicional), endpoint));
            if (adicional != null) {
                esperarSinPermiso(fallos, endpoint, "con " + exacto + " sin " + adicional,
                        hacer(personaCon(exacto), endpoint));
            }
            if (requisito.nivel() == NivelPermiso.EDITAR) {
                String ver = NivelPermiso.VER.de(requisito.modulo());
                esperarSinPermiso(fallos, endpoint, "con solo " + ver, hacer(personaCon(ver, adicional), endpoint));
            } else {
                String editar = NivelPermiso.EDITAR.de(requisito.modulo());
                esperarAutorizado(fallos, endpoint, "con " + editar, hacer(personaCon(editar, adicional), endpoint));
            }
            String otroModulo = otroModulo(requisito.modulo());
            esperarSinPermiso(fallos, endpoint, "con " + otroModulo, hacer(personaCon(otroModulo), endpoint));
        }
        assertThat(fallos).isEmpty();
    }

    @Test
    void sinEntidadActivaUnEndpointConPermisoResponde409() throws Exception {
        Persona persona = Persona.nueva("Persona de dos entidades", "hermano");
        UUID usuario = datos.usuarioEn(persona, entidadA, entidadB);
        datos.perfil(usuario, entidadA, "ADMINISTRADOR");
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(persona);

        List<String> fallos = new ArrayList<>();
        for (Endpoint endpoint : conPermiso()) {
            MvcResult resultado = hacer(navegador, endpoint);
            if (resultado.getResponse().getStatus() != 409 || !"sin_entidad_activa".equals(error(resultado))) {
                fallos.add(endpoint + " sin entidad activa → " + describir(resultado));
            }
        }
        assertThat(fallos).isEmpty();
    }

    @Test
    void soloElSuperAdminUsaLosEndpointsDePlataforma() throws Exception {
        datos.perfil(usuarioDe(deA), entidadA, "ADMINISTRADOR");
        Navegador superAdmin = new Navegador(mvc, AUTH);
        superAdmin.entrar(Persona.nueva("SuperAdmin de prueba", "superadmin"));

        List<String> fallos = new ArrayList<>();
        for (Endpoint endpoint : declarados(SoloSuperAdmin.class)) {
            esperarSinPermiso(fallos, endpoint, "Administrador de entidad", hacer(deA, endpoint));
            esperarAutorizado(fallos, endpoint, "SuperAdmin", hacer(superAdmin, endpoint));
        }
        assertThat(fallos).isEmpty();
    }

    @Test
    void losEndpointsDeSesionExigenHaberEntradoYNadaMas() throws Exception {
        List<String> fallos = new ArrayList<>();
        for (Endpoint endpoint : declarados(SoloSesion.class)) {
            MvcResult anonimo = hacer(new Navegador(mvc, AUTH), endpoint);
            if (anonimo.getResponse().getStatus() != 401) {
                fallos.add(endpoint + " sin sesión → " + describir(anonimo));
            }
            esperarAutorizado(fallos, endpoint, "hermano sin permisos", hacer(deA, endpoint));
        }
        assertThat(fallos).isEmpty();
    }

    @Test
    void lasRutasSinSesionSonExactamenteLasDeclaradas() {
        Set<String> declaradas = declarados(SinSesion.class).stream()
                .map(Endpoint::ruta)
                .collect(Collectors.toCollection(TreeSet::new));
        assertThat(declaradas).containsExactlyInAnyOrderElementsOf(Arrays.asList(LoginConfig.RUTAS_SIN_SESION));
    }

    /** Valores iniciales de cada perfil base (S12) contra todos los endpoints con permiso. */
    @Test
    void cadaPerfilBaseVeLoQueLeDaLaMatrizInicial() throws Exception {
        List<String> fallos = new ArrayList<>();
        for (String codigo : PERFILES_BASE) {
            Set<String> permisos = permisosDe(codigo);
            Navegador navegador = personaConPerfilBase(codigo);
            assertThat((List<String>) JsonPath.read(navegador.hacer(
                    get("/api/yo"))
                    .getResponse().getContentAsString(), "$.permisos"))
                    .as("/api/yo de " + codigo).containsExactlyInAnyOrderElementsOf(permisos);
            for (Endpoint endpoint : conPermiso()) {
                RequierePermiso requisito = endpoint.requisito();
                MvcResult resultado = hacer(navegador, endpoint);
                String adicional = PERMISOS_ADICIONALES.get(endpoint.metodo().name() + " " + endpoint.ruta());
                boolean cumpleAdicional = adicional == null || InterceptorPermisos.cumple(permisos,
                        Modulo.valueOf(adicional.split(":")[0]), NivelPermiso.valueOf(adicional.split(":")[1]));
                if (InterceptorPermisos.cumple(permisos, requisito.modulo(), requisito.nivel()) && cumpleAdicional) {
                    esperarAutorizado(fallos, endpoint, codigo, resultado);
                } else {
                    esperarSinPermiso(fallos, endpoint, codigo, resultado);
                }
            }
        }
        assertThat(fallos).isEmpty();
        // Comprobaciones explícitas, por si cambiaran a la vez la matriz inicial y la API.
        assertThat(permisosDe("HERMANO")).noneMatch(p -> p.startsWith("ACCESOS") || p.startsWith("CONFIGURACION:EDITAR"));
        assertThat(permisosDe("PRESIDENCIA")).noneMatch(p -> p.endsWith(":EDITAR"));
        assertThat(permisosDe("ADMINISTRADOR")).contains("ACCESOS:EDITAR", "CONFIGURACION:EDITAR");
    }

    // --- Preparación ---------------------------------------------------------------------------------

    /** Persona de la entidad A con un perfil personalizado que solo tiene los permisos indicados. */
    private Navegador personaCon(String permiso, String adicional) throws Exception {
        return adicional == null ? personaCon(permiso) : personaCon(permiso, new String[] {adicional});
    }

    private Navegador personaCon(String permiso, String[] adicionales) throws Exception {
        String[] todos = new String[adicionales.length + 1];
        todos[0] = permiso;
        System.arraycopy(adicionales, 0, todos, 1, adicionales.length);
        return personaCon(todos);
    }

    private Navegador personaCon(String... permisos) throws Exception {
        String codigo = "P_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID perfil = UUID.randomUUID();
        jdbc.update("INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable) VALUES (?, ?, ?, ?, 'PERSONALIZADO', true)",
                perfil, entidadA, codigo, codigo);
        for (String permiso : permisos) {
            String[] partes = permiso.split(":");
            jdbc.update("INSERT INTO permiso_perfil (id, entidad_id, perfil_id, modulo, nivel) VALUES (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), entidadA, perfil, partes[0], partes[1]);
        }
        Persona persona = Persona.nueva("Persona con " + String.join(",", permisos), "hermano");
        UUID usuario = datos.usuarioEn(persona, entidadA);
        datos.perfil(usuario, entidadA, codigo);
        return entrar(persona, entidadA);
    }

    private Navegador personaConPerfilBase(String codigo) throws Exception {
        Persona persona = Persona.nueva("Persona " + codigo, "hermano");
        UUID usuario = datos.usuarioEn(persona, entidadA);
        datos.perfil(usuario, entidadA, codigo);
        UUID perfil = jdbc.queryForObject("SELECT id FROM perfil WHERE entidad_id = ? AND codigo = ?", UUID.class,
                entidadA, codigo);
        for (Map.Entry<Modulo, NivelPermiso> permiso : CatalogoPerfiles.permisosIniciales(codigo).entrySet()) {
            jdbc.update("""
                    INSERT INTO permiso_perfil (id, entidad_id, perfil_id, modulo, nivel) VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT (perfil_id, modulo) DO NOTHING""",
                    UUID.randomUUID(), entidadA, perfil, permiso.getKey().name(), permiso.getValue().name());
        }
        return entrar(persona, entidadA);
    }

    /** Permisos efectivos esperados de un perfil base: fijos más valores iniciales, gana el más alto. */
    private static Set<String> permisosDe(String codigo) {
        Map<Modulo, NivelPermiso> iniciales = new java.util.EnumMap<>(CatalogoPerfiles.permisosIniciales(codigo));
        CatalogoPerfiles.fijosDe(codigo).forEach((modulo, nivel) ->
                iniciales.merge(modulo, nivel, (a, b) -> a.compareTo(b) >= 0 ? a : b));
        return iniciales.entrySet().stream().map(e -> e.getValue().de(e.getKey())).collect(Collectors.toSet());
    }

    private UUID usuarioDe(Navegador navegador) throws Exception {
        String yo = navegador.hacer(get("/api/yo"))
                .getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(yo, "$.usuario.id"));
    }

    private static String otroModulo(Modulo modulo) {
        Modulo otro = modulo == Modulo.CENSO ? Modulo.TABLON : Modulo.CENSO;
        return NivelPermiso.EDITAR.de(otro);
    }

    // --- Recorrido de la API ---------------------------------------------------------------------------

    private record Endpoint(HttpMethod metodo, String ruta, HandlerMethod manejador,
            Class<?> declaracion, boolean multipart) {

        RequierePermiso requisito() {
            RequierePermiso enMetodo = AnnotatedElementUtils.findMergedAnnotation(manejador.getMethod(), RequierePermiso.class);
            return enMetodo != null ? enMetodo
                    : AnnotatedElementUtils.findMergedAnnotation(manejador.getBeanType(), RequierePermiso.class);
        }

        @Override
        public String toString() {
            return metodo + " " + ruta;
        }
    }

    private List<Endpoint> endpoints() {
        List<Endpoint> lista = new ArrayList<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entrada : rutas.getHandlerMethods().entrySet()) {
            RequestMappingInfo info = entrada.getKey();
            HandlerMethod manejador = entrada.getValue();
            List<Class<? extends java.lang.annotation.Annotation>> declaradas = InterceptorPermisos.declaraciones(manejador);
            boolean multipart = info.getConsumesCondition().getConsumableMediaTypes().stream()
                    .anyMatch(MediaType.MULTIPART_FORM_DATA::includes);
            Set<RequestMethod> metodos = info.getMethodsCondition().getMethods();
            for (String patron : info.getPatternValues()) {
                if (!patron.startsWith("/api/") || patron.equals(RUTA_SIN_DECLARACION)
                        || patron.startsWith(RUTAS_ERRORES_DE_PRUEBA)) {
                    continue;
                }
                for (RequestMethod metodo : metodos.isEmpty() ? Set.of(RequestMethod.GET) : metodos) {
                    lista.add(new Endpoint(metodo.asHttpMethod(), patron, manejador,
                            declaradas.size() == 1 ? declaradas.getFirst() : null, multipart));
                }
            }
        }
        lista.sort(Comparator.comparing(Endpoint::toString));
        return lista;
    }

    private List<Endpoint> conPermiso() {
        return declarados(RequierePermiso.class);
    }

    private List<Endpoint> declarados(Class<?> declaracion) {
        return endpoints.stream().filter(e -> e.declaracion() == declaracion).toList();
    }

    private MvcResult hacer(Navegador navegador, Endpoint endpoint) throws Exception {
        String url = endpoint.ruta().replaceAll("\\{[^}]+}", UUID.randomUUID().toString());
        if (endpoint.multipart()) {
            return navegador.hacerConCsrf(multipart(endpoint.metodo(), url));
        }
        AbstractMockHttpServletRequestBuilder<?> peticion = request(endpoint.metodo(), url);
        if (endpoint.metodo() == HttpMethod.GET) {
            return navegador.hacer(peticion);
        }
        return navegador.hacerConCsrf(peticion.contentType(MediaType.APPLICATION_JSON).content("{}"));
    }

    private static void esperarSinPermiso(List<String> fallos, Endpoint endpoint, String quien, MvcResult resultado)
            throws Exception {
        if (resultado.getResponse().getStatus() != 403 || !SIN_PERMISO.equals(error(resultado))) {
            fallos.add(endpoint + " " + quien + ": se esperaba 403 sin_permiso → " + describir(resultado));
        }
    }

    private static void esperarAutorizado(List<String> fallos, Endpoint endpoint, String quien, MvcResult resultado)
            throws Exception {
        int estado = resultado.getResponse().getStatus();
        String error = error(resultado);
        boolean denegado = estado == 401 || (estado == 403 && SIN_PERMISO.equals(error))
                || (estado == 409 && "sin_entidad_activa".equals(error));
        if (denegado) {
            fallos.add(endpoint + " " + quien + ": se esperaba acceso → " + describir(resultado));
        }
    }

    private static String error(MvcResult resultado) throws Exception {
        String cuerpo = resultado.getResponse().getContentAsString();
        if (cuerpo.isBlank() || !cuerpo.trim().startsWith("{")) {
            return null;
        }
        try {
            return JsonPath.read(cuerpo, "$.error");
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String describir(MvcResult resultado) throws Exception {
        return resultado.getResponse().getStatus() + " " + error(resultado);
    }
}

package es.mananta.censo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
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

/** Portal del hermano: inicio, mis datos, mi familia y solicitudes de cambio (S20). */
class PortalHermanoIT extends PruebaAccesoCruzado {

    private static final String HERMANOS = "/api/censo/hermanos";
    private static final String PORTAL = "/api/portal";
    private static final String SOLICITUDES = "/api/censo/solicitudes";
    private static final String DNI = "12345678Z";
    private static final String IBAN = "ES9121000418450200051332";

    private Navegador gestorA;
    private Navegador gestorB;

    @BeforeEach
    void gestores() throws Exception {
        AUTH.olvidarFallos();
        gestorA = personaCon(entidadA, "CENSO:EDITAR");
        gestorB = personaCon(entidadB, "CENSO:EDITAR");
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void unHermanoNoPuedeVerLaFichaDeOtroQueNoPagaEl() throws Exception {
        String padre = crear(gestorA, "Padre", null, null);
        String hija = crear(gestorA, "Hija", null, null);
        String otro = crear(gestorA, "Otro", null, null);
        String deBaja = crear(gestorA, "Baja", null, null);
        String deB = crear(gestorB, "DeB", null, null);
        pagador(gestorA, hija, padre);
        pagador(gestorA, deBaja, padre);
        assertThat(estado(gestorA.hacerConCsrf(json(post(HERMANOS + "/" + deBaja + "/baja"),
                "{\"motivo\": \"VOLUNTARIA\"}")))).isEqualTo(200);

        Navegador elPadre = hermanoCon(entidadA, padre);
        List<String> familia = JsonPath.read(cuerpo(elPadre.hacer(get(PORTAL + "/familia"))), "$[*].nombre");
        assertThat(familia).containsExactly("Hija");
        String dependiente = cuerpo(elPadre.hacer(get(PORTAL + "/familia/" + hija)));
        assertThat((String) JsonPath.read(dependiente, "$.nombre")).isEqualTo("Hija");

        // Otro de su entidad, uno que ya no es activo, uno de otra entidad e inexistente: igual que si no existiera.
        String esperado = null;
        for (String id : List.of(otro, deBaja, deB, UUID.randomUUID().toString())) {
            MvcResult resultado = elPadre.hacer(get(PORTAL + "/familia/" + id));
            assertThat(estado(resultado)).as(id).isEqualTo(404);
            assertThat(error(resultado)).isEqualTo("no_encontrado");
            String cuerpo = cuerpo(resultado).replaceAll("\"instance\":\"[^\"]*\"", "");
            if (esperado == null) {
                esperado = cuerpo;
            }
            assertThat(cuerpo).as("misma respuesta para %s", id).isEqualTo(esperado);
        }

        // La hija no ve la ficha de su pagador, solo su nombre en «mis datos».
        Navegador laHija = hermanoCon(entidadA, hija);
        assertThat(estado(laHija.hacer(get(PORTAL + "/familia/" + padre)))).isEqualTo(404);
        assertThat((List<?>) JsonPath.read(cuerpo(laHija.hacer(get(PORTAL + "/familia"))), "$")).isEmpty();
        String misDatos = cuerpo(laHija.hacer(get(PORTAL + "/mis-datos")));
        assertThat((String) JsonPath.read(misDatos, "$.pagador.nombre")).isEqualTo("Padre");
        String inicio = cuerpo(laHija.hacer(get(PORTAL + "/inicio")));
        assertThat((String) JsonPath.read(inicio, "$.ficha.nombre")).isEqualTo("Hija");
        assertThat((String) JsonPath.read(inicio, "$.pagador.nombre")).isEqualTo("Padre");
        assertThat((List<String>) JsonPath.read(cuerpo(elPadre.hacer(get(PORTAL + "/inicio"))),
                "$.dependientes[*].nombre")).containsExactly("Hija");
    }

    // --- Mis datos -------------------------------------------------------------------------------

    @Test
    void misDatosLlevanDniEIbanEnmascaradosYLosDependientesDatosReducidos() throws Exception {
        String padre = crear(gestorA, "Titular", DNI, IBAN);
        String hijo = crearCompleto(gestorA, "Menor");
        pagador(gestorA, hijo, padre);
        Navegador titular = hermanoCon(entidadA, padre);

        String misDatos = cuerpo(titular.hacer(get(PORTAL + "/mis-datos")));
        assertThat((String) JsonPath.read(misDatos, "$.dniFinal")).isEqualTo("678Z");
        assertThat((String) JsonPath.read(misDatos, "$.ibanFinal")).isEqualTo("1332");
        assertThat((String) JsonPath.read(misDatos, "$.categoria")).isEqualTo("Adulto");
        assertThat((Boolean) JsonPath.read(misDatos, "$.mandatoVigente")).isFalse();
        assertThat(misDatos).doesNotContain(DNI).doesNotContain(IBAN).doesNotContain("observaciones");

        String dependiente = cuerpo(titular.hacer(get(PORTAL + "/familia/" + hijo)));
        assertThat(dependiente).doesNotContain("600111222").doesNotContain("Calle Mayor").doesNotContain("87654321X")
                .doesNotContain("telefono").doesNotContain("dni").doesNotContain("iban");
        assertThat((String) JsonPath.read(dependiente, "$.categoria")).isEqualTo("Adulto");

        // Leer los datos propios no se audita (es el interesado).
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'hermano.consultar' AND recurso_id = ?",
                Long.class, padre)).isZero();
    }

    @Test
    void sinFichaVinculadaElPortalLoExplicaYNoDevuelveDatos() throws Exception {
        String inicio = cuerpo(deA.hacer(get(PORTAL + "/inicio")));
        assertThat((Object) JsonPath.read(inicio, "$.ficha")).isNull();
        assertThat((List<?>) JsonPath.read(inicio, "$.dependientes")).isEmpty();
        for (String ruta : List.of("/mis-datos", "/familia", "/solicitud")) {
            MvcResult resultado = deA.hacer(get(PORTAL + ruta));
            assertThat(estado(resultado)).as(ruta).isEqualTo(404);
            assertThat(error(resultado)).isEqualTo("sin_ficha");
        }
        assertThat(error(deA.hacerConCsrf(json(post(PORTAL + "/solicitud"), "{\"telefono\": \"600000000\"}"))))
                .isEqualTo("sin_ficha");
    }

    @Test
    void laFichaSaleDeLaEntidadActivaYCambiaAlCambiarDeEntidad() throws Exception {
        String enA = crear(gestorA, "EnA", null, null);
        String enB = crear(gestorB, "EnB", null, null);
        Persona persona = Persona.nueva("Hermano en dos entidades", "hermano");
        UUID usuario = datos.usuarioEn(persona, entidadA, entidadB);
        vincular(usuario, entidadA, enA);
        vincular(usuario, entidadB, enB);
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(persona);

        cambiarEntidad(navegador, entidadA);
        assertThat((String) JsonPath.read(cuerpo(navegador.hacer(get(PORTAL + "/mis-datos"))), "$.nombre")).isEqualTo("EnA");
        // Aunque pida por id la ficha que tiene en B, desde A no existe.
        assertThat(estado(navegador.hacer(get(PORTAL + "/familia/" + enB)))).isEqualTo(404);
        cambiarEntidad(navegador, entidadB);
        assertThat((String) JsonPath.read(cuerpo(navegador.hacer(get(PORTAL + "/mis-datos"))), "$.nombre")).isEqualTo("EnB");
        // Ningún parámetro del navegador cambia de ficha.
        assertThat((String) JsonPath.read(cuerpo(navegador.hacer(get(PORTAL + "/mis-datos").param("hermanoId", enA))),
                "$.nombre")).isEqualTo("EnB");
    }

    // --- Solicitudes -----------------------------------------------------------------------------

    @Test
    void elHermanoPideUnCambioYSecretariaLoAplica() throws Exception {
        String id = crear(gestorA, "Solicitante", null, null);
        Navegador hermano = hermanoCon(entidadA, id);

        MvcResult pedida = hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"), """
                {"telefono": "611 222 333", "localidad": "Puente Genil", "email": null,
                 "comentario": "Mi segundo apellido lleva tilde"}"""));
        assertThat(estado(pedida)).as(cuerpo(pedida)).isEqualTo(201);
        String solicitud = JsonPath.read(cuerpo(pedida), "$.id");
        assertThat((List<String>) JsonPath.read(cuerpo(pedida), "$.campos")).containsExactly("telefono", "localidad");
        // El teléfono propuesto se guarda cifrado.
        assertThat(jdbc.queryForObject("SELECT telefono FROM solicitud_cambio_datos WHERE id = ?", String.class,
                UUID.fromString(solicitud))).doesNotContain("611").startsWith("v");

        // Una sola pendiente.
        MvcResult otra = hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"), "{\"provincia\": \"Córdoba\"}"));
        assertThat(estado(otra)).isEqualTo(409);
        assertThat(error(otra)).isEqualTo("solicitud_pendiente");

        assertThat((Integer) JsonPath.read(cuerpo(gestorA.hacer(get(SOLICITUDES + "/pendientes"))), "$.pendientes"))
                .isEqualTo(1);
        String lista = cuerpo(gestorA.hacer(get(SOLICITUDES).param("estado", "PENDIENTE")));
        assertThat((List<String>) JsonPath.read(lista, "$.elementos[*].id")).containsExactly(solicitud);
        String detalle = cuerpo(gestorA.hacer(get(SOLICITUDES + "/" + solicitud)));
        assertThat((String) JsonPath.read(detalle, "$.cambios[0].campo")).isEqualTo("telefono");
        assertThat((Object) JsonPath.read(detalle, "$.cambios[0].actual")).isNull();
        assertThat((String) JsonPath.read(detalle, "$.cambios[0].propuesto")).isEqualTo("611 222 333");

        // Con VER no se aplica.
        Navegador consultor = personaCon(entidadA, "CENSO:VER");
        assertThat(estado(consultor.hacerConCsrf(post(SOLICITUDES + "/" + solicitud + "/aplicar")))).isEqualTo(403);

        MvcResult aplicada = gestorA.hacerConCsrf(post(SOLICITUDES + "/" + solicitud + "/aplicar"));
        assertThat(estado(aplicada)).as(cuerpo(aplicada)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(aplicada), "$.estado")).isEqualTo("APLICADA");
        String misDatos = cuerpo(hermano.hacer(get(PORTAL + "/mis-datos")));
        assertThat((String) JsonPath.read(misDatos, "$.telefono")).isEqualTo("611 222 333");
        assertThat((String) JsonPath.read(misDatos, "$.localidad")).isEqualTo("Puente Genil");
        assertThat((String) JsonPath.read(cuerpo(hermano.hacer(get(PORTAL + "/solicitud"))), "$.estado"))
                .isEqualTo("APLICADA");

        // Aplicar otra vez no cambia nada ni envía otro correo.
        MvcResult otraVez = gestorA.hacerConCsrf(post(SOLICITUDES + "/" + solicitud + "/aplicar"));
        assertThat(estado(otraVez)).isEqualTo(409);
        assertThat(error(otraVez)).isEqualTo("solicitud_resuelta");
        assertThat(correos("solicitud-aplicada")).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT detalle ->> 'campos' FROM auditoria WHERE accion = 'hermano.editar' AND recurso_id = ?
                   AND detalle ->> 'origen' = 'solicitud'""", String.class, id)).isEqualTo("telefono,localidad");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE detalle::text LIKE '%611 222 333%'",
                Long.class)).isZero();

        // Resuelta la anterior, puede pedir otra.
        assertThat(estado(hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"), "{\"provincia\": \"Córdoba\"}"))))
                .isEqualTo(201);
    }

    @Test
    void unaSolicitudSinCambiosNoSeGuardaYLosFormatosSeValidan() throws Exception {
        String id = crearCompleto(gestorA, "Completo");
        Navegador hermano = hermanoCon(entidadA, id);
        // Mismos valores que ya tiene: no hay cambio.
        MvcResult igual = hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"), "{\"telefono\": \"600111222\"}"));
        assertThat(estado(igual)).isEqualTo(422);
        assertThat(estado(hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"), "{}")))).isEqualTo(422);
        assertThat(estado(hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"), "{\"email\": \"no-es-correo\"}"))))
                .isEqualTo(422);
        assertThat(estado(hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"), "{\"telefono\": \"llámame\"}"))))
                .isEqualTo(422);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM solicitud_cambio_datos WHERE hermano_id = ?", Long.class,
                UUID.fromString(id))).isZero();

        // Vacío pide quitar el dato.
        MvcResult quitar = hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"), "{\"telefono\": \"\"}"));
        assertThat(estado(quitar)).isEqualTo(201);
        String solicitud = JsonPath.read(cuerpo(quitar), "$.id");
        gestorA.hacerConCsrf(post(SOLICITUDES + "/" + solicitud + "/aplicar"));
        assertThat((Object) JsonPath.read(cuerpo(hermano.hacer(get(PORTAL + "/mis-datos"))), "$.telefono")).isNull();
    }

    @Test
    void secretariaRechazaConMotivoYElHermanoLoVe() throws Exception {
        String id = crear(gestorA, "Rechazado", null, null);
        Navegador hermano = hermanoCon(entidadA, id);
        String solicitud = JsonPath.read(cuerpo(hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"),
                "{\"comentario\": \"Cambiadme el nombre\"}"))), "$.id");

        assertThat(estado(gestorA.hacerConCsrf(json(post(SOLICITUDES + "/" + solicitud + "/rechazar"),
                "{\"motivo\": \"  \"}")))).isEqualTo(422);
        MvcResult rechazada = gestorA.hacerConCsrf(json(post(SOLICITUDES + "/" + solicitud + "/rechazar"),
                "{\"motivo\": \"Trae el DNI a Secretaría\"}"));
        assertThat(estado(rechazada)).as(cuerpo(rechazada)).isEqualTo(200);
        String mia = cuerpo(hermano.hacer(get(PORTAL + "/solicitud")));
        assertThat((String) JsonPath.read(mia, "$.estado")).isEqualTo("RECHAZADA");
        assertThat((String) JsonPath.read(mia, "$.motivoRechazo")).isEqualTo("Trae el DNI a Secretaría");
        assertThat(correos("solicitud-rechazada")).isEqualTo(1);
        assertThat(error(gestorA.hacerConCsrf(post(SOLICITUDES + "/" + solicitud + "/aplicar"))))
                .isEqualTo("solicitud_resuelta");
    }

    @Test
    void soloQuienLaPideLaAnulaYSoloMientrasEstaPendiente() throws Exception {
        String uno = crear(gestorA, "Uno", null, null);
        String dos = crear(gestorA, "Dos", null, null);
        Navegador hermanoUno = hermanoCon(entidadA, uno);
        Navegador hermanoDos = hermanoCon(entidadA, dos);
        String solicitud = JsonPath.read(cuerpo(hermanoUno.hacerConCsrf(json(post(PORTAL + "/solicitud"),
                "{\"localidad\": \"Aguilar\"}"))), "$.id");

        assertThat(error(hermanoDos.hacerConCsrf(delete(PORTAL + "/solicitud/" + solicitud)))).isEqualTo("no_encontrado");
        assertThat(estado(hermanoUno.hacerConCsrf(delete(PORTAL + "/solicitud/" + solicitud)))).isEqualTo(204);
        assertThat(error(hermanoUno.hacerConCsrf(delete(PORTAL + "/solicitud/" + solicitud))))
                .isEqualTo("solicitud_resuelta");
        assertThat(error(gestorA.hacerConCsrf(post(SOLICITUDES + "/" + solicitud + "/aplicar"))))
                .isEqualTo("solicitud_resuelta");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'solicitud.anular' AND recurso_id = ?",
                Long.class, solicitud)).isEqualTo(1);
    }

    @Test
    void dosSolicitudesALaVezDejanUnaSolaPendiente() throws Exception {
        String id = crear(gestorA, "Impaciente", null, null);
        Navegador hermano = hermanoCon(entidadA, id);
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        try {
            List<Callable<MvcResult>> tareas = List.of(
                    () -> hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"), "{\"localidad\": \"Lucena\"}")),
                    () -> hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"), "{\"localidad\": \"Cabra\"}")));
            List<Integer> estados = new ArrayList<>();
            for (Future<MvcResult> f : hilos.invokeAll(tareas)) {
                estados.add(estado(f.get()));
            }
            assertThat(estados).containsExactlyInAnyOrder(201, 409);
        } finally {
            hilos.shutdown();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM solicitud_cambio_datos WHERE hermano_id = ?", Long.class,
                UUID.fromString(id))).isEqualTo(1);
    }

    @Test
    void lasSolicitudesDeUnaEntidadNoSeVenNiSeResuelvenDesdeOtra() throws Exception {
        String id = crear(gestorA, "DeA", null, null);
        Navegador hermano = hermanoCon(entidadA, id);
        String solicitud = JsonPath.read(cuerpo(hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"),
                "{\"localidad\": \"Montilla\"}"))), "$.id");

        assertThat(error(gestorB.hacer(get(SOLICITUDES + "/" + solicitud)))).isEqualTo("no_encontrado");
        assertThat(error(gestorB.hacerConCsrf(post(SOLICITUDES + "/" + solicitud + "/aplicar")))).isEqualTo("no_encontrado");
        assertThat(error(gestorB.hacerConCsrf(json(post(SOLICITUDES + "/" + solicitud + "/rechazar"),
                "{\"motivo\": \"No\"}")))).isEqualTo("no_encontrado");
        assertThat(cuerpo(gestorB.hacer(get(SOLICITUDES)))).doesNotContain(solicitud);
        assertThat((Integer) JsonPath.read(cuerpo(gestorB.hacer(get(SOLICITUDES + "/pendientes"))), "$.pendientes"))
                .isZero();
        // Un hermano de B tampoco la anula.
        String enB = crear(gestorB, "EnB", null, null);
        assertThat(error(hermanoCon(entidadB, enB).hacerConCsrf(delete(PORTAL + "/solicitud/" + solicitud))))
                .isEqualTo("no_encontrado");
        assertThat(jdbc.queryForObject("SELECT estado FROM solicitud_cambio_datos WHERE id = ?", String.class,
                UUID.fromString(solicitud))).isEqualTo("PENDIENTE");
    }

    @Test
    void sinPermisoDeCensoNoSeVenLasSolicitudesPeroElPortalSi() throws Exception {
        String id = crear(gestorA, "SoloPortal", null, null);
        Navegador hermano = hermanoCon(entidadA, id);
        assertThat(estado(hermano.hacer(get(SOLICITUDES)))).isEqualTo(403);
        assertThat(estado(hermano.hacer(get(PORTAL + "/mis-datos")))).isEqualTo(200);
    }

    @Test
    void conLaEntidadEnSoloLecturaNoSePidenCambiosYDeBajaNoSeAplican() throws Exception {
        String id = crear(gestorA, "Lector", null, null);
        Navegador hermano = hermanoCon(entidadA, id);
        String solicitud = JsonPath.read(cuerpo(hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"),
                "{\"localidad\": \"Estepa\"}"))), "$.id");
        hermano.hacerConCsrf(delete(PORTAL + "/solicitud/" + solicitud));

        datos.estadoEntidad(entidadA, "SOLO_LECTURA");
        MvcResult bloqueada = hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"), "{\"localidad\": \"Écija\"}"));
        assertThat(estado(bloqueada)).isEqualTo(409);
        assertThat(error(bloqueada)).isEqualTo("entidad_solo_lectura");
        assertThat(estado(hermano.hacer(get(PORTAL + "/mis-datos")))).isEqualTo(200);
        datos.estadoEntidad(entidadA, "ACTIVA");

        String otra = JsonPath.read(cuerpo(hermano.hacerConCsrf(json(post(PORTAL + "/solicitud"),
                "{\"localidad\": \"Écija\"}"))), "$.id");
        assertThat(estado(gestorA.hacerConCsrf(json(post(HERMANOS + "/" + id + "/baja"),
                "{\"motivo\": \"VOLUNTARIA\"}")))).isEqualTo(200);
        assertThat(error(gestorA.hacerConCsrf(post(SOLICITUDES + "/" + otra + "/aplicar")))).isEqualTo("ya_de_baja");
        assertThat(estado(gestorA.hacerConCsrf(json(post(SOLICITUDES + "/" + otra + "/rechazar"),
                "{\"motivo\": \"Causó baja\"}")))).isEqualTo(200);
    }

    // --- Utilidades ------------------------------------------------------------------------------

    /** Persona con acceso (perfil Hermano, sin permisos de matriz) vinculada a la ficha. */
    private Navegador hermanoCon(UUID entidad, String hermanoId) throws Exception {
        Persona persona = Persona.nueva("Hermano " + hermanoId.substring(0, 8), "hermano");
        UUID usuario = datos.usuarioEn(persona, entidad);
        datos.perfil(usuario, entidad, "HERMANO");
        vincular(usuario, entidad, hermanoId);
        return entrar(persona, entidad);
    }

    private void vincular(UUID usuario, UUID entidad, String hermanoId) {
        jdbc.update("UPDATE membresia SET hermano_id = ? WHERE usuario_id = ? AND entidad_id = ?",
                UUID.fromString(hermanoId), usuario, entidad);
    }

    private static void cambiarEntidad(Navegador navegador, UUID entidad) throws Exception {
        MvcResult cambio = navegador.hacerConCsrf(json(put("/api/yo/entidad-activa"),
                "{\"entidadId\": \"" + entidad + "\"}"));
        assertThat(estado(cambio)).as(cuerpo(cambio)).isEqualTo(200);
    }

    private Navegador personaCon(UUID entidad, String... permisos) throws Exception {
        String codigo = "P_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID perfil = UUID.randomUUID();
        jdbc.update("INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable) VALUES (?, ?, ?, ?, 'PERSONALIZADO', true)",
                perfil, entidad, codigo, codigo);
        for (String permiso : permisos) {
            String[] partes = permiso.split(":");
            jdbc.update("INSERT INTO permiso_perfil (id, entidad_id, perfil_id, modulo, nivel) VALUES (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), entidad, perfil, partes[0], partes[1]);
        }
        Persona persona = Persona.nueva("Persona con " + String.join(",", permisos), "hermano");
        UUID usuario = datos.usuarioEn(persona, entidad);
        datos.perfil(usuario, entidad, codigo);
        return entrar(persona, entidad);
    }

    private String crear(Navegador navegador, String nombre, String dni, String iban) throws Exception {
        String extra = (dni == null ? "" : ", \"dni\": \"" + dni + "\"") + (iban == null ? "" : ", \"iban\": \"" + iban + "\"");
        return id(navegador.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba"%s}""".formatted(nombre, extra))));
    }

    private String crearCompleto(Navegador navegador, String nombre) throws Exception {
        return id(navegador.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "dni": "87654321X", "telefono": "600111222",
                 "direccion": "Calle Mayor 1", "codigoPostal": "14500", "localidad": "Puente Genil",
                 "provincia": "Córdoba", "fechaNacimiento": "2012-05-01"}""".formatted(nombre))));
    }

    private void pagador(Navegador navegador, String hermano, String pagador) throws Exception {
        String nombre = jdbc.queryForObject("SELECT nombre FROM hermano WHERE id = ?", String.class,
                UUID.fromString(hermano));
        MvcResult resultado = navegador.hacerConCsrf(json(put(HERMANOS + "/" + hermano), """
                {"nombre": "%s", "apellido1": "Prueba", "pagadorId": "%s"}""".formatted(nombre, pagador)));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(200);
    }

    private long correos(String plantilla) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM auditoria WHERE accion = 'correo.encolar' AND entidad_id = ?
                   AND detalle ->> 'plantilla' = ?""", Long.class, entidadA, plantilla);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder peticion, String cuerpo) {
        return peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    private static String id(MvcResult resultado) throws Exception {
        assertThat(resultado.getResponse().getStatus()).as(resultado.getResponse().getContentAsString()).isEqualTo(201);
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.id");
    }

    private static int estado(MvcResult resultado) {
        return resultado.getResponse().getStatus();
    }

    private static String cuerpo(MvcResult resultado) throws Exception {
        return resultado.getResponse().getContentAsString();
    }

    private static String error(MvcResult resultado) throws Exception {
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.error");
    }
}

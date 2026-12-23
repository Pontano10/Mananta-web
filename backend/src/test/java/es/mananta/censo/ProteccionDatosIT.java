package es.mananta.censo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Exportación, supresión y anonimización de los datos de un hermano (S44). */
class ProteccionDatosIT extends PruebaAccesoCruzado {

    private static final String HERMANOS = "/api/censo/hermanos";
    private static final String DNI = "12345678Z";
    private static final String IBAN = "ES9121000418450200051332";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    @Autowired
    private AnonimizacionHermanos anonimizacion;

    private Navegador administradorA;
    private Navegador administradorB;
    private Navegador secretariaA;
    private UUID usuarioA;

    @BeforeEach
    void gestores() throws Exception {
        AUTH.olvidarFallos();
        for (UUID entidad : List.of(entidadA, entidadB)) {
            jdbc.update("""
                    INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable)
                    VALUES (?, ?, 'HERMANO', 'Hermano', 'BASE', false) ON CONFLICT (entidad_id, codigo) DO NOTHING""",
                    UUID.randomUUID(), entidad);
        }
        administradorA = personaCon(entidadA, "CENSO:EDITAR", "CONFIGURACION:EDITAR");
        usuarioA = ultimoUsuario;
        administradorB = personaCon(entidadB, "CENSO:EDITAR", "CONFIGURACION:EDITAR");
        secretariaA = personaCon(entidadA, "CENSO:EDITAR", "CONFIGURACION:VER");
    }

    // --- Exportación ----------------------------------------------------------------------------

    @Test
    void laExportacionLlevaTodosSusDatosEnClaroYQuedaAuditada() throws Exception {
        String id = crearCompleto(administradorA, "Exporta", 501);
        jdbc.update("UPDATE hermano SET observaciones = 'Nota interna' WHERE id = ?", UUID.fromString(id));

        MvcResult r = secretariaA.hacer(get(HERMANOS + "/" + id + "/datos-personales"));

        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        assertThat(r.getResponse().getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        assertThat(r.getResponse().getHeader("Content-Disposition")).contains("datos-hermano-501-");
        assertThat(r.getResponse().getHeader("Cache-Control")).contains("no-store");
        String json = cuerpo(r);
        assertThat((String) JsonPath.read(json, "$.formato")).isEqualTo("mananta-datos-hermano/1");
        assertThat((String) JsonPath.read(json, "$.ficha.dni")).as("el DNI va completo").isEqualTo(DNI);
        assertThat((String) JsonPath.read(json, "$.ficha.iban")).as("y el IBAN también").isEqualTo(IBAN);
        assertThat((String) JsonPath.read(json, "$.ficha.observaciones")).isEqualTo("Nota interna");
        assertThat((List<?>) JsonPath.read(json, "$.censo.periodos")).hasSize(1);
        Map<String, Object> modulos = JsonPath.read(json, "$.modulos");
        assertThat(modulos).containsKeys("acceso", "documentos", "donativos", "reservas", "secretaria", "tablon",
                "tesoreria");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'hermano.exportar_datos'"
                + " AND recurso_id = ? AND entidad_id = ?", Long.class, id, entidadA)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT detalle::text FROM auditoria WHERE accion = 'hermano.exportar_datos'"
                + " AND recurso_id = ?", String.class, id)).as("sin valores en la auditoría").doesNotContain(DNI, IBAN);
    }

    @Test
    void laExportacionSeLimitaPorHora() throws Exception {
        String id = crear(administradorA, "Limite", 502);
        for (int i = 0; i < ProteccionDatosService.MAXIMO_EXPORTACIONES_HORA; i++) {
            assertThat(estado(administradorA.hacer(get(HERMANOS + "/" + id + "/datos-personales")))).isEqualTo(200);
        }
        MvcResult r = administradorA.hacer(get(HERMANOS + "/" + id + "/datos-personales"));
        assertThat(estado(r)).isEqualTo(429);
    }

    @Test
    void elHermanoDescargaSusDatosDesdeElPortalYSoloLosSuyos() throws Exception {
        String suyo = crearCompleto(administradorA, "Portal", 503);
        String otro = crear(administradorA, "Otro", 504);
        Navegador hermano = hermanoCon(entidadA, suyo);

        MvcResult r = hermano.hacer(get("/api/portal/mis-datos/exportacion"));

        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(r), "$.ficha.numero")).isEqualTo(503);
        assertThat(cuerpo(r)).doesNotContain("\"Otro\"");
        assertThat(estado(hermano.hacer(get(HERMANOS + "/" + otro + "/datos-personales"))))
                .as("la ruta de Gestión exige CENSO:EDITAR").isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT detalle->>'origen' FROM auditoria WHERE accion = 'hermano.exportar_datos'"
                + " AND recurso_id = ?", String.class, suyo)).isEqualTo("portal");

        Navegador sinFicha = personaCon(entidadA, "TABLON:VER");
        assertThat(error(sinFicha.hacer(get("/api/portal/mis-datos/exportacion")))).isEqualTo("sin_ficha");
    }

    // --- Supresión ------------------------------------------------------------------------------

    @Test
    void suprimirExigeBajaConfiguracionYConfirmacion() throws Exception {
        String id = crear(administradorA, "Activo", 505);

        MvcResult sinConfiguracion = secretariaA.hacerConCsrf(json(post(HERMANOS + "/" + id + "/supresion"),
                "{\"numero\": 505}"));
        assertThat(estado(sinConfiguracion)).as("Secretaría no suprime").isEqualTo(403);
        assertThat(estado(secretariaA.hacer(get(HERMANOS + "/" + id + "/supresion")))).isEqualTo(403);

        String previa = cuerpo(administradorA.hacer(get(HERMANOS + "/" + id + "/supresion")));
        assertThat((Boolean) JsonPath.read(previa, "$.posible")).isFalse();
        assertThat((List<String>) JsonPath.read(previa, "$.impedimentos")).containsExactly("no_esta_de_baja");

        MvcResult activo = administradorA.hacerConCsrf(json(post(HERMANOS + "/" + id + "/supresion"), "{\"numero\": 505}"));
        assertThat(error(activo)).isEqualTo("supresion_impedida");
        assertThat((String) JsonPath.read(cuerpo(activo), "$.detail")).contains("no_esta_de_baja");

        baja(administradorA, id);
        MvcResult malNumero = administradorA.hacerConCsrf(json(post(HERMANOS + "/" + id + "/supresion"),
                "{\"numero\": 1}"));
        assertThat(estado(malNumero)).isEqualTo(422);
        assertThat(jdbc.queryForObject("SELECT suprimido_el IS NULL FROM hermano WHERE id = ?", Boolean.class,
                UUID.fromString(id))).isTrue();
    }

    @Test
    void conRecibosPorCobrarOAccesoVigenteNoSeSuprime() throws Exception {
        String id = crear(administradorA, "Debe", 506);
        baja(administradorA, id);
        UUID recibo = recibo(UUID.fromString(id), LocalDate.now(MADRID));

        assertThat((List<String>) JsonPath.read(cuerpo(administradorA.hacer(get(HERMANOS + "/" + id + "/supresion"))),
                "$.impedimentos")).containsExactly("recibos_abiertos");

        cobrar(recibo, LocalDate.now(MADRID));
        Persona persona = Persona.nueva("Vinculado", "hermano");
        UUID usuario = datos.usuarioEn(persona, entidadA);
        jdbc.update("UPDATE membresia SET hermano_id = ? WHERE usuario_id = ? AND entidad_id = ?",
                UUID.fromString(id), usuario, entidadA);
        assertThat((List<String>) JsonPath.read(cuerpo(administradorA.hacer(get(HERMANOS + "/" + id + "/supresion"))),
                "$.impedimentos")).containsExactly("acceso_vigente");

        datos.bajaMembresia(usuario, entidadA);
        String previa = cuerpo(administradorA.hacer(get(HERMANOS + "/" + id + "/supresion")));
        assertThat((Boolean) JsonPath.read(previa, "$.posible")).isTrue();
        assertThat((String) JsonPath.read(previa, "$.conservarHasta"))
                .as("6 años desde el fin del año del último cobro")
                .isEqualTo(LocalDate.of(LocalDate.now(MADRID).getYear() + 6, 12, 31).toString());
    }

    @Test
    void suprimirBorraLoQueNoHaceFaltaYConservaLoContableBloqueado() throws Exception {
        String id = crearCompleto(administradorA, "Suprime", 507);
        UUID hermano = UUID.fromString(id);
        LocalDate hoy = LocalDate.now(MADRID);
        UUID recibo = recibo(hermano, hoy);
        cobrar(recibo, hoy);
        jdbc.update("""
                INSERT INTO solicitud_cambio_datos (id, entidad_id, hermano_id, solicitado_por, campos, localidad, estado)
                VALUES (?, ?, ?, ?, 'localidad', 'Écija', 'PENDIENTE')""", UUID.randomUUID(), entidadA, hermano, usuarioA);
        jdbc.update("INSERT INTO cuota_fraccionamiento_hermano (entidad_id, hermano_id, fraccionamiento) VALUES (?, ?, 'MENSUAL')",
                entidadA, hermano);
        baja(administradorA, id);

        MvcResult r = administradorA.hacerConCsrf(json(post(HERMANOS + "/" + id + "/supresion"), "{\"numero\": 507}"));

        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        String ficha = cuerpo(r);
        assertThat((String) JsonPath.read(ficha, "$.nombre")).as("el nombre se conserva bloqueado").isEqualTo("Suprime");
        assertThat((Object) JsonPath.read(ficha, "$.dni")).isNull();
        assertThat((Object) JsonPath.read(ficha, "$.email")).isNull();
        assertThat((Object) JsonPath.read(ficha, "$.ibanFinal")).isNull();
        assertThat((String) JsonPath.read(ficha, "$.supresion.conservarHasta"))
                .isEqualTo(LocalDate.of(hoy.getYear() + 6, 12, 31).toString());
        Map<String, Object> fila = jdbc.queryForMap("SELECT * FROM hermano WHERE id = ?", hermano);
        for (String columna : List.of("dni", "dni_huella", "fecha_nacimiento", "sexo", "email", "telefono", "direccion",
                "codigo_postal", "localidad", "provincia", "iban", "observaciones", "pagador_id")) {
            assertThat(fila.get(columna)).as(columna).isNull();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM solicitud_cambio_datos WHERE hermano_id = ?", Long.class,
                hermano)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cuota_fraccionamiento_hermano WHERE hermano_id = ?",
                Long.class, hermano)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recibo WHERE id = ?", Long.class, recibo))
                .as("lo contable se conserva").isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'hermano.suprimir_datos'"
                + " AND recurso_id = ?", Long.class, id)).isEqualTo(1);

        // Desaparece del censo y ya no se toca.
        assertThat(cuerpo(administradorA.hacer(get(HERMANOS)))).doesNotContain(id);
        assertThat(cuerpo(administradorA.hacer(get(HERMANOS).param("buscar", "Suprime")))).doesNotContain(id);
        assertThat(error(administradorA.hacerConCsrf(json(put(HERMANOS + "/" + id),
                "{\"nombre\": \"Otra\", \"apellido1\": \"Vez\"}")))).isEqualTo("datos_suprimidos");
        assertThat(error(administradorA.hacerConCsrf(json(post(HERMANOS + "/" + id + "/reingreso"), "{}"))))
                .isEqualTo("datos_suprimidos");
        assertThat(error(administradorA.hacer(get(HERMANOS + "/" + id + "/datos-personales"))))
                .isEqualTo("datos_suprimidos");
        assertThat(error(administradorA.hacerConCsrf(json(post(HERMANOS + "/" + id + "/supresion"),
                "{\"numero\": 507}")))).as("dos veces no").isEqualTo("datos_suprimidos");

        // No se anonimiza antes de plazo; sí al acabar.
        assertThat(anonimizacion.anonimizarVencidas(hoy)).isZero();
        jdbc.update("UPDATE hermano SET conservar_hasta = ? WHERE id = ?", hoy.minusDays(1), hermano);
        assertThat(anonimizacion.anonimizarVencidas(hoy)).isGreaterThanOrEqualTo(1);
        Map<String, Object> anonima = jdbc.queryForMap("SELECT nombre, apellido1, apellido2, anonimizado_el FROM hermano"
                + " WHERE id = ?", hermano);
        assertThat(anonima.get("nombre")).isEqualTo("Hermano");
        assertThat(anonima.get("apellido1")).isEqualTo("suprimido");
        assertThat(anonima.get("apellido2")).isNull();
        assertThat(anonima.get("anonimizado_el")).isNotNull();
        assertThat(anonimizacion.anonimizarVencidas(hoy)).as("idempotente").isZero();
    }

    @Test
    void sinNadaQueConservarSeAnonimizaEnElMomento() throws Exception {
        String id = crear(administradorA, "Nada", 508);
        baja(administradorA, id);

        MvcResult r = administradorA.hacerConCsrf(json(post(HERMANOS + "/" + id + "/supresion"), "{\"numero\": 508}"));

        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(r), "$.nombre")).isEqualTo("Hermano");
        assertThat((String) JsonPath.read(cuerpo(r), "$.supresion.anonimizadoEl")).isNotNull();
    }

    // --- Acceso cruzado -------------------------------------------------------------------------

    @Test
    void desdeOtraEntidadNiSeExportaNiSeSuprime() throws Exception {
        String id = crearCompleto(administradorA, "Ajeno", 509);
        baja(administradorA, id);

        assertThat(error(administradorB.hacer(get(HERMANOS + "/" + id + "/datos-personales")))).isEqualTo("no_encontrado");
        assertThat(error(administradorB.hacer(get(HERMANOS + "/" + id + "/supresion")))).isEqualTo("no_encontrado");
        assertThat(error(administradorB.hacerConCsrf(json(post(HERMANOS + "/" + id + "/supresion"),
                "{\"numero\": 509}")))).isEqualTo("no_encontrado");
        assertThat(jdbc.queryForObject("SELECT dni IS NOT NULL AND suprimido_el IS NULL FROM hermano WHERE id = ?",
                Boolean.class, UUID.fromString(id))).as("intacto en A").isTrue();
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private UUID ultimoUsuario;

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
        ultimoUsuario = datos.usuarioEn(persona, entidad);
        datos.perfil(ultimoUsuario, entidad, codigo);
        return entrar(persona, entidad);
    }

    private Navegador hermanoCon(UUID entidad, String hermanoId) throws Exception {
        Persona persona = Persona.nueva("Hermano " + hermanoId.substring(0, 8), "hermano");
        UUID usuario = datos.usuarioEn(persona, entidad);
        datos.perfil(usuario, entidad, "HERMANO");
        jdbc.update("UPDATE membresia SET hermano_id = ? WHERE usuario_id = ? AND entidad_id = ?",
                UUID.fromString(hermanoId), usuario, entidad);
        return entrar(persona, entidad);
    }

    private String crear(Navegador navegador, String nombre, int numero) throws Exception {
        return id(navegador.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "numero": %d}""".formatted(nombre, numero))));
    }

    private String crearCompleto(Navegador navegador, String nombre, int numero) throws Exception {
        return id(navegador.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "apellido2": "Datos", "numero": %d, "dni": "%s", "iban": "%s",
                 "email": "persona@ejemplo.test", "telefono": "600000000", "direccion": "Calle Falsa 1",
                 "codigoPostal": "14500", "localidad": "Puente Genil", "provincia": "Córdoba",
                 "fechaNacimiento": "1980-05-01", "sexo": "MUJER"}"""
                .formatted(nombre, numero, DNI, IBAN))));
    }

    private void baja(Navegador navegador, String id) throws Exception {
        MvcResult r = navegador.hacerConCsrf(json(post(HERMANOS + "/" + id + "/baja"), "{\"motivo\": \"VOLUNTARIA\"}"));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
    }

    /** Recibo pendiente de 10 € de una cuota extraordinaria de prueba. */
    private UUID recibo(UUID hermano, LocalDate fecha) {
        UUID cuota = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO cuota_extraordinaria (id, entidad_id, concepto, importe, fecha_cargo, alcance, creado_por)
                VALUES (?, ?, 'Prueba S44', 10, ?, 'TODOS', ?)""", cuota, entidadA, fecha, usuarioA);
        UUID id = UUID.randomUUID();
        Integer numero = jdbc.queryForObject("SELECT coalesce(max(numero), 0) + 1 FROM recibo WHERE entidad_id = ?"
                + " AND ejercicio = ?", Integer.class, entidadA, fecha.getYear());
        jdbc.update("""
                INSERT INTO recibo (id, entidad_id, ejercicio, numero, tipo, cuota_extraordinaria_id, hermano_id,
                    pagador_id, plazo, plazos, mes_inicio, fecha_inicio, fecha_fin, concepto, importe, forma_pago, creado_por)
                VALUES (?, ?, ?, ?, 'EXTRAORDINARIA', ?, ?, ?, 1, 1, 1, ?, ?, 'Prueba S44', 10, 'VENTANILLA', ?)""",
                id, entidadA, fecha.getYear(), numero, cuota, hermano, hermano, fecha, fecha, usuarioA);
        return id;
    }

    private void cobrar(UUID recibo, LocalDate fecha) {
        jdbc.update("""
                INSERT INTO cobro (id, entidad_id, recibo_id, fecha, importe, medio, creado_por)
                VALUES (?, ?, ?, ?, 10, 'EFECTIVO', ?)""", UUID.randomUUID(), entidadA, recibo, fecha, usuarioA);
        jdbc.update("UPDATE recibo SET estado = 'COBRADO', importe_cobrado = 10 WHERE id = ?", recibo);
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

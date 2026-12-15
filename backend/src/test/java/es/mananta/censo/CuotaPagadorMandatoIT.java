package es.mananta.censo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Categorías de cuota, pagador y mandato SEPA (S17). */
class CuotaPagadorMandatoIT extends PruebaAccesoCruzado {

    private static final String HERMANOS = "/api/censo/hermanos";
    private static final String CATEGORIAS = "/api/censo/categorias";
    private static final String IBAN = "ES9121000418450200051332";
    private static final String OTRO_IBAN = "ES7620770024003102575766";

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
    void noSePuedeCrearUnCicloDePagadores() throws Exception {
        String madre = crear(gestorA, "Madre", null);
        String hijo = crear(gestorA, "Hijo", null);
        assertThat(estado(pagador(gestorA, hijo, madre))).isEqualTo(200);

        // Ciclo de dos: la madre no puede tener como pagador a su hijo.
        assertThat(campoConError(pagador(gestorA, madre, hijo))).isEqualTo("pagadorId");
        // Ni ella misma.
        assertThat(campoConError(pagador(gestorA, madre, madre))).isEqualTo("pagadorId");
        // Cadena: el nieto no puede tener como pagador al hijo (que ya es pagado por su madre).
        String nieto = crear(gestorA, "Nieto", null);
        assertThat(campoConError(pagador(gestorA, nieto, hijo))).isEqualTo("pagadorId");
        // Y la madre, que paga a otros, tampoco puede tener pagador.
        String abuela = crear(gestorA, "Abuela", null);
        assertThat(campoConError(pagador(gestorA, madre, abuela))).isEqualTo("pagadorId");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM hermano WHERE entidad_id = ? AND pagador_id IS NOT NULL",
                Long.class, entidadA)).isEqualTo(1);
        String ficha = cuerpo(gestorA.hacer(get(HERMANOS + "/" + madre)));
        assertThat((List<String>) JsonPath.read(ficha, "$.dependientes[*].nombre")).containsExactly("Hijo");
        assertThat((String) JsonPath.read(cuerpo(gestorA.hacer(get(HERMANOS + "/" + hijo))), "$.pagador.nombre"))
                .isEqualTo("Madre");
    }

    @Test
    void dosAsignacionesCruzadasALaVezNoFormanUnCiclo() throws Exception {
        for (int intento = 0; intento < 5; intento++) {
            String a = crear(gestorA, "A" + intento, null);
            String b = crear(gestorA, "B" + intento, null);
            ExecutorService hilos = Executors.newFixedThreadPool(2);
            try {
                List<Callable<MvcResult>> tareas = List.of(() -> pagador(gestorA, a, b), () -> pagador(gestorA, b, a));
                List<Integer> estados = new ArrayList<>();
                for (Future<MvcResult> f : hilos.invokeAll(tareas)) {
                    estados.add(estado(f.get()));
                }
                assertThat(estados).contains(200);
            } finally {
                hilos.shutdown();
            }
            assertThat(jdbc.queryForObject("SELECT count(*) FROM hermano WHERE id IN (?, ?) AND pagador_id IS NOT NULL",
                    Long.class, UUID.fromString(a), UUID.fromString(b))).isEqualTo(1);
        }
    }

    @Test
    void darDeBajaAUnPagadorAvisaYLiberaASusDependientes() throws Exception {
        String padre = crear(gestorA, "Padre", IBAN);
        String hija = crear(gestorA, "Hija", null);
        String hijo = crear(gestorA, "Hijo", null);
        pagador(gestorA, hija, padre);
        pagador(gestorA, hijo, padre);
        assertThat(estado(mandato(gestorA, padre, "PADRE-1", "2024-01-10"))).isEqualTo(201);

        // La ficha del pagador trae sus dependientes: el diálogo de baja los muestra antes de confirmar.
        assertThat((List<String>) JsonPath.read(cuerpo(gestorA.hacer(get(HERMANOS + "/" + padre))),
                "$.dependientes[*].nombre")).containsExactly("Hija", "Hijo");

        MvcResult baja = gestorA.hacerConCsrf(json(post(HERMANOS + "/" + padre + "/baja"),
                "{\"motivo\": \"VOLUNTARIA\"}"));
        assertThat(estado(baja)).isEqualTo(200);
        assertThat((List<?>) JsonPath.read(cuerpo(baja), "$.dependientes")).isEmpty();
        assertThat((Object) JsonPath.read(cuerpo(baja), "$.mandato")).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM hermano WHERE pagador_id = ?", Long.class,
                UUID.fromString(padre))).isZero();
        assertThat(jdbc.queryForObject("SELECT estado || '/' || motivo_cancelacion FROM mandato_sepa WHERE hermano_id = ?",
                String.class, UUID.fromString(padre))).isEqualTo("CANCELADO/BAJA_HERMANO");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM auditoria WHERE accion = 'hermano.pagador' AND recurso_id IN (?, ?)
                   AND detalle ->> 'causa' = 'baja_pagador'""", Long.class, hija, hijo)).isEqualTo(2);
        // Un pagador de baja no se puede asignar.
        assertThat(campoConError(pagador(gestorA, hija, padre))).isEqualTo("pagadorId");
    }

    // --- Categorías ------------------------------------------------------------------------------

    @Test
    void cadaEntidadEmpiezaConSusCategoriasYLasFichasTomanLaDePorDefecto() throws Exception {
        List<String> nombres = JsonPath.read(cuerpo(gestorA.hacer(get(CATEGORIAS))), "$[*].nombre");
        assertThat(nombres).containsExactly("Adulto", "Menor", "Jubilado");

        String id = crear(gestorA, "Nuevo", null);
        String ficha = cuerpo(gestorA.hacer(get(HERMANOS + "/" + id)));
        assertThat((String) JsonPath.read(ficha, "$.categoria.nombre")).isEqualTo("Adulto");

        String menor = categoria(gestorA, "Menor");
        assertThat(estado(gestorA.hacerConCsrf(json(put(HERMANOS + "/" + id), """
                {"nombre": "Nuevo", "apellido1": "Prueba", "categoriaId": "%s"}""".formatted(menor))))).isEqualTo(200);
        String listado = cuerpo(gestorA.hacer(get(HERMANOS).param("categoria", menor)));
        assertThat((List<String>) JsonPath.read(listado, "$.elementos[*].nombre")).containsExactly("Nuevo");
        assertThat((Integer) JsonPath.read(cuerpo(gestorA.hacer(get(CATEGORIAS))), "$[1].hermanos")).isEqualTo(1);
    }

    @Test
    void unaCategoriaEnUsoNoSeBorraYUnaDesactivadaNoSeAsigna() throws Exception {
        String menor = categoria(gestorA, "Menor");
        String id = crear(gestorA, "Menor de edad", null);
        gestorA.hacerConCsrf(json(put(HERMANOS + "/" + id), """
                {"nombre": "Menor de edad", "apellido1": "Prueba", "categoriaId": "%s"}""".formatted(menor)));

        MvcResult borrar = gestorA.hacerConCsrf(delete(CATEGORIAS + "/" + menor));
        assertThat(estado(borrar)).isEqualTo(409);
        assertThat(error(borrar)).isEqualTo("en_uso");

        assertThat(estado(gestorA.hacerConCsrf(json(put(CATEGORIAS + "/" + menor + "/activa"), "{\"activa\": false}"))))
                .isEqualTo(200);
        // Quien ya la tenía la conserva al guardar su ficha; una ficha nueva no la puede recibir.
        assertThat(estado(gestorA.hacerConCsrf(json(put(HERMANOS + "/" + id), """
                {"nombre": "Menor de edad", "apellido1": "Prueba", "categoriaId": "%s"}""".formatted(menor)))))
                .isEqualTo(200);
        assertThat(campoConError(gestorA.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "Otro", "apellido1": "Prueba", "categoriaId": "%s"}""".formatted(menor)))))
                .isEqualTo("categoriaId");

        // La de por defecto ni se desactiva ni se borra; siempre hay exactamente una.
        String adulto = categoria(gestorA, "Adulto");
        assertThat(campoConError(gestorA.hacerConCsrf(json(put(CATEGORIAS + "/" + adulto + "/activa"),
                "{\"activa\": false}")))).isEqualTo("activa");
        assertThat(campoConError(gestorA.hacerConCsrf(delete(CATEGORIAS + "/" + adulto)))).isEqualTo("porDefecto");
        String jubilado = categoria(gestorA, "Jubilado");
        assertThat(estado(gestorA.hacerConCsrf(put(CATEGORIAS + "/" + jubilado + "/por-defecto")))).isEqualTo(200);
        assertThat(jdbc.queryForList("SELECT nombre FROM categoria_cuota WHERE entidad_id = ? AND por_defecto",
                String.class, entidadA)).containsExactly("Jubilado");
        // Una sin uso sí se borra.
        assertThat(estado(gestorA.hacerConCsrf(delete(CATEGORIAS + "/" + adulto)))).isEqualTo(204);
    }

    @Test
    void elNombreDeUnaCategoriaEsUnicoEnLaEntidad() throws Exception {
        MvcResult repetida = gestorA.hacerConCsrf(json(post(CATEGORIAS), "{\"nombre\": \"menor\"}"));
        assertThat(estado(repetida)).isEqualTo(409);
        assertThat(error(repetida)).isEqualTo("nombre_repetido");
        assertThat(estado(gestorB.hacerConCsrf(json(post(CATEGORIAS), "{\"nombre\": \"Familia\"}")))).isEqualTo(201);
        assertThat(estado(gestorA.hacerConCsrf(json(post(CATEGORIAS), "{\"nombre\": \"Familia\"}")))).isEqualTo(201);
    }

    // --- Mandatos --------------------------------------------------------------------------------

    @Test
    void unHermanoConCuentaTieneUnSoloMandatoVigenteConReferenciaUnicaEnSuEntidad() throws Exception {
        String id = crear(gestorA, "Titular", IBAN);
        String ficha = cuerpo(gestorA.hacer(get(HERMANOS + "/" + id)));
        assertThat((List<String>) JsonPath.read(ficha, "$.avisosCobro")).containsExactly("CUENTA_SIN_MANDATO");

        String sugerida = JsonPath.read(cuerpo(gestorA.hacer(get(HERMANOS + "/" + id + "/mandatos/referencia-sugerida"))),
                "$.referencia");
        assertThat(sugerida).matches("H\\d{6}-01");
        MvcResult alta = mandato(gestorA, id, sugerida.toLowerCase(), "2024-03-01");
        assertThat(estado(alta)).isEqualTo(201);
        assertThat((String) JsonPath.read(cuerpo(alta), "$.referencia")).isEqualTo(sugerida);
        assertThat((String) JsonPath.read(cuerpo(alta), "$.tipo")).isEqualTo("CORE");

        MvcResult segundo = mandato(gestorA, id, "OTRA-REF", "2024-03-01");
        assertThat(estado(segundo)).isEqualTo(409);
        assertThat(error(segundo)).isEqualTo("mandato_vigente_existe");

        String otro = crear(gestorA, "Otro titular", OTRO_IBAN);
        MvcResult repetida = mandato(gestorA, otro, sugerida, "2024-03-01");
        assertThat(estado(repetida)).isEqualTo(409);
        assertThat(error(repetida)).isEqualTo("referencia_duplicada");
        // La misma referencia en otra entidad (otro acreedor) es válida.
        String deB = crear(gestorB, "De B", IBAN);
        assertThat(estado(mandato(gestorB, deB, sugerida, "2024-03-01"))).isEqualTo(201);

        ficha = cuerpo(gestorA.hacer(get(HERMANOS + "/" + id)));
        assertThat((List<String>) JsonPath.read(ficha, "$.avisosCobro")).isEmpty();
        assertThat((String) JsonPath.read(ficha, "$.mandato.referencia")).isEqualTo(sugerida);
    }

    @Test
    void validacionesDelMandato() throws Exception {
        String sinCuenta = crear(gestorA, "Sin cuenta", null);
        assertThat(campoConError(mandato(gestorA, sinCuenta, "REF-1", "2024-01-01"))).isEqualTo("iban");

        String id = crear(gestorA, "Con cuenta", IBAN);
        assertThat(campoConError(mandato(gestorA, id, "CON ESPACIO", "2024-01-01"))).isEqualTo("referencia");
        assertThat(campoConError(mandato(gestorA, id, "/EMPIEZA", "2024-01-01"))).isEqualTo("referencia");
        assertThat(campoConError(mandato(gestorA, id, "DOBLE//BARRA", "2024-01-01"))).isEqualTo("referencia");
        assertThat(campoConError(mandato(gestorA, id, "ÑANDÚ", "2024-01-01"))).isEqualTo("referencia");
        assertThat(campoConError(mandato(gestorA, id, "X".repeat(36), "2024-01-01"))).isEqualTo("referencia");
        assertThat(campoConError(mandato(gestorA, id, "FUTURA", "2999-01-01"))).isEqualTo("fechaFirma");
    }

    @Test
    void quitarLaCuentaCancelaElMandatoYCambiarlaAvisa() throws Exception {
        String id = crear(gestorA, "Cambia", IBAN);
        String mandatoId = id(mandato(gestorA, id, "CAMBIA-1", "2024-01-01"));

        gestorA.hacerConCsrf(json(put(HERMANOS + "/" + id), """
                {"nombre": "Cambia", "apellido1": "Prueba", "iban": "%s"}""".formatted(OTRO_IBAN)));
        String ficha = cuerpo(gestorA.hacer(get(HERMANOS + "/" + id)));
        assertThat((List<String>) JsonPath.read(ficha, "$.avisosCobro")).containsExactly("CUENTA_CAMBIADA");

        gestorA.hacerConCsrf(json(put(HERMANOS + "/" + id), """
                {"nombre": "Cambia", "apellido1": "Prueba", "quitarIban": true}"""));
        List<String> estados = JsonPath.read(cuerpo(gestorA.hacer(get(HERMANOS + "/" + id + "/mandatos"))),
                "$[*].motivoCancelacion");
        assertThat(estados).containsExactly("CUENTA_RETIRADA");
        // Un mandato cancelado ya no se corrige ni se cancela otra vez.
        assertThat(estado(gestorA.hacerConCsrf(json(put(HERMANOS + "/" + id + "/mandatos/" + mandatoId),
                "{\"referencia\": \"CAMBIA-2\", \"fechaFirma\": \"2024-01-01\"}")))).isEqualTo(409);
        assertThat(estado(gestorA.hacerConCsrf(json(post(HERMANOS + "/" + id + "/mandatos/" + mandatoId + "/cancelacion"),
                "{\"motivo\": \"OTRO\"}")))).isEqualTo(409);
    }

    @Test
    void corregirYCancelarAManoUnMandato() throws Exception {
        String id = crear(gestorA, "Corrige", IBAN);
        String mandatoId = id(mandato(gestorA, id, "MAL-1", "2024-01-01"));

        MvcResult corregido = gestorA.hacerConCsrf(json(put(HERMANOS + "/" + id + "/mandatos/" + mandatoId),
                "{\"referencia\": \"BIEN-1\", \"fechaFirma\": \"2024-02-01\"}"));
        assertThat(estado(corregido)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(corregido), "$.referencia")).isEqualTo("BIEN-1");

        MvcResult cancelado = gestorA.hacerConCsrf(json(
                post(HERMANOS + "/" + id + "/mandatos/" + mandatoId + "/cancelacion"),
                "{\"motivo\": \"PETICION_DEUDOR\", \"observacion\": \"Firma uno nuevo\"}"));
        assertThat(estado(cancelado)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(cancelado), "$.estado")).isEqualTo("CANCELADO");
        // Tras cancelar, se puede registrar uno nuevo.
        assertThat(estado(mandato(gestorA, id, "BIEN-2", "2024-03-01"))).isEqualTo(201);
    }

    @Test
    void avisaDeMandatosSinUsoEn36MesesYDePagadoresSinMandato() throws Exception {
        String padre = crear(gestorA, "Padre", IBAN);
        String hija = crear(gestorA, "Hija", null);
        pagador(gestorA, hija, padre);
        assertThat((List<String>) JsonPath.read(cuerpo(gestorA.hacer(get(HERMANOS + "/" + hija))), "$.avisosCobro"))
                .containsExactly("PAGADOR_SIN_MANDATO");

        mandato(gestorA, padre, "VIEJO-1", "2020-01-01");
        assertThat((List<String>) JsonPath.read(cuerpo(gestorA.hacer(get(HERMANOS + "/" + hija))), "$.avisosCobro"))
                .isEmpty();
        assertThat((List<String>) JsonPath.read(cuerpo(gestorA.hacer(get(HERMANOS + "/" + padre))), "$.avisosCobro"))
                .containsExactly("MANDATO_SIN_USO");
        // Un cobro reciente lo renueva (lo apuntarán las remesas, S30).
        jdbc.update("UPDATE mandato_sepa SET fecha_ultimo_cobro = CURRENT_DATE WHERE hermano_id = ?",
                UUID.fromString(padre));
        assertThat((List<String>) JsonPath.read(cuerpo(gestorA.hacer(get(HERMANOS + "/" + padre))), "$.avisosCobro"))
                .isEmpty();
    }

    // --- Autorización y acceso cruzado -----------------------------------------------------------

    @Test
    void conCensoVerSinEditarNoSeCambianCategoriasPagadoresNiMandatos() throws Exception {
        String madre = crear(gestorA, "Madre", IBAN);
        String hijo = crear(gestorA, "Hijo", null);
        Navegador consultor = personaCon(entidadA, "CENSO:VER");
        String adulto = categoria(gestorA, "Adulto");

        assertThat(estado(consultor.hacer(get(CATEGORIAS)))).isEqualTo(200);
        assertThat(estado(consultor.hacer(get(HERMANOS + "/" + madre + "/mandatos")))).isEqualTo(200);
        for (MvcResult r : List.of(
                consultor.hacerConCsrf(json(post(CATEGORIAS), "{\"nombre\": \"Colada\"}")),
                consultor.hacerConCsrf(json(put(CATEGORIAS + "/" + adulto), "{\"nombre\": \"Cambiada\"}")),
                consultor.hacerConCsrf(delete(CATEGORIAS + "/" + adulto)),
                pagador(consultor, hijo, madre),
                mandato(consultor, madre, "COLADO-1", "2024-01-01"),
                consultor.hacer(get(HERMANOS + "/" + madre + "/mandatos/referencia-sugerida")))) {
            assertThat(estado(r)).as(r.getRequest().getMethod() + " " + r.getRequest().getRequestURI()).isEqualTo(403);
        }
    }

    @Test
    void desdeOtraEntidadNoSeAlcanzanCategoriasPagadoresNiMandatos() throws Exception {
        String madre = crear(gestorA, "Madre", IBAN);
        String hijo = crear(gestorA, "Hijo", null);
        String mandatoId = id(mandato(gestorA, madre, "SECRETO-1", "2024-01-01"));
        String menorA = categoria(gestorA, "Menor");
        String deB = crear(gestorB, "De B", IBAN);

        // Rutas de A desde B: 404.
        for (MvcResult r : List.of(
                gestorB.hacer(get(HERMANOS + "/" + madre + "/mandatos")),
                gestorB.hacer(get(HERMANOS + "/" + madre + "/mandatos/referencia-sugerida")),
                mandato(gestorB, madre, "INTRUSO-1", "2024-01-01"),
                gestorB.hacerConCsrf(json(put(HERMANOS + "/" + madre + "/mandatos/" + mandatoId),
                        "{\"referencia\": \"INTRUSO-2\", \"fechaFirma\": \"2024-01-01\"}")),
                gestorB.hacerConCsrf(json(post(HERMANOS + "/" + madre + "/mandatos/" + mandatoId + "/cancelacion"),
                        "{\"motivo\": \"OTRO\"}")),
                gestorB.hacerConCsrf(json(put(CATEGORIAS + "/" + menorA), "{\"nombre\": \"Robada\"}")),
                gestorB.hacerConCsrf(json(put(CATEGORIAS + "/" + menorA + "/activa"), "{\"activa\": false}")),
                gestorB.hacerConCsrf(put(CATEGORIAS + "/" + menorA + "/por-defecto")),
                gestorB.hacerConCsrf(delete(CATEGORIAS + "/" + menorA)))) {
            assertThat(estado(r)).as(r.getRequest().getMethod() + " " + r.getRequest().getRequestURI()).isEqualTo(404);
        }
        // Un mandato de A tampoco se alcanza desde una ficha de B.
        assertThat(estado(gestorB.hacerConCsrf(json(post(HERMANOS + "/" + deB + "/mandatos/" + mandatoId + "/cancelacion"),
                "{\"motivo\": \"OTRO\"}")))).isEqualTo(404);
        // Ids de A en el cuerpo: ni pagador ni categoría (422, sin revelar si existen).
        assertThat(campoConError(pagador(gestorB, deB, madre))).isEqualTo("pagadorId");
        assertThat(campoConError(gestorB.hacerConCsrf(json(put(HERMANOS + "/" + deB), """
                {"nombre": "De B", "apellido1": "Prueba", "categoriaId": "%s"}""".formatted(menorA)))))
                .isEqualTo("categoriaId");
        // Listados de B sin datos de A.
        assertThat(cuerpo(gestorB.hacer(get(CATEGORIAS)))).doesNotContain(menorA);
        assertThat(cuerpo(gestorB.hacer(get(HERMANOS).param("categoria", menorA)))).doesNotContain(hijo);

        assertThat(jdbc.queryForObject("SELECT estado FROM mandato_sepa WHERE id = ?", String.class,
                UUID.fromString(mandatoId))).isEqualTo("VIGENTE");
        assertThat(jdbc.queryForObject("SELECT nombre FROM categoria_cuota WHERE id = ?", String.class,
                UUID.fromString(menorA))).isEqualTo("Menor");
    }

    @Test
    void laBaseImpideReferenciasCruzadasEntreEntidadesYDosMandatosVigentes() throws Exception {
        String deA = crear(gestorA, "De A", IBAN);
        String deB = crear(gestorB, "De B", IBAN);
        String categoriaB = categoria(gestorB, "Adulto");

        assertThatThrownBy(() -> jdbc.update("UPDATE hermano SET pagador_id = ? WHERE id = ?",
                UUID.fromString(deB), UUID.fromString(deA))).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE hermano SET categoria_cuota_id = ? WHERE id = ?",
                UUID.fromString(categoriaB), UUID.fromString(deA))).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO mandato_sepa (id, entidad_id, hermano_id, referencia, fecha_firma, iban_huella_firma)
                VALUES (?, ?, ?, 'CRUZADO', '2024-01-01', 'x')""", UUID.randomUUID(), entidadB, UUID.fromString(deA)))
                .isInstanceOf(DataIntegrityViolationException.class);
        mandato(gestorA, deA, "UNO", "2024-01-01");
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO mandato_sepa (id, entidad_id, hermano_id, referencia, fecha_firma, iban_huella_firma)
                VALUES (?, ?, ?, 'DOS', '2024-01-01', 'x')""", UUID.randomUUID(), entidadA, UUID.fromString(deA)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE categoria_cuota SET por_defecto = true WHERE entidad_id = ?",
                entidadA)).isInstanceOf(DataIntegrityViolationException.class);
    }

    // --- Utilidades ------------------------------------------------------------------------------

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

    private String crear(Navegador navegador, String nombre, String iban) throws Exception {
        String cuenta = iban == null ? "" : ", \"iban\": \"" + iban + "\"";
        return id(navegador.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba"%s}""".formatted(nombre, cuenta))));
    }

    private MvcResult pagador(Navegador navegador, String hermano, String pagador) throws Exception {
        String nombre = jdbc.queryForObject("SELECT nombre FROM hermano WHERE id = ?", String.class,
                UUID.fromString(hermano));
        return navegador.hacerConCsrf(json(put(HERMANOS + "/" + hermano), """
                {"nombre": "%s", "apellido1": "Prueba", "pagadorId": "%s"}""".formatted(nombre, pagador)));
    }

    private MvcResult mandato(Navegador navegador, String hermano, String referencia, String fecha) throws Exception {
        return navegador.hacerConCsrf(json(post(HERMANOS + "/" + hermano + "/mandatos"),
                "{\"referencia\": \"" + referencia + "\", \"fechaFirma\": \"" + fecha + "\"}"));
    }

    private String categoria(Navegador navegador, String nombre) throws Exception {
        List<String> ids = JsonPath.read(cuerpo(navegador.hacer(get(CATEGORIAS))),
                "$[?(@.nombre == '" + nombre + "')].id");
        return ids.getFirst();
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

    private static String campoConError(MvcResult resultado) throws Exception {
        assertThat(resultado.getResponse().getStatus()).as(resultado.getResponse().getContentAsString()).isEqualTo(422);
        List<String> campos = JsonPath.read(resultado.getResponse().getContentAsString(), "$.campos[*].campo");
        return campos.getFirst();
    }
}

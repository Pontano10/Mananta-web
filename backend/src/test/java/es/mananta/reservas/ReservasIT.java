package es.mananta.reservas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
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

/**
 * Solicitud y aprobación de reservas (S37): reglas al pedir, solapes (también simultáneos y en la base de datos),
 * recibo, evento «ocupado», correos, permisos, módulo apagado y acceso cruzado.
 */
class ReservasIT extends PruebaAccesoCruzado {

    private static final String ESPACIOS = "/api/reservas/espacios";
    private static final String SOLICITUDES = "/api/reservas/solicitudes";
    private static final String PORTAL = "/api/reservas/portal";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private Navegador gestorA;
    private Navegador gestorB;
    private String cuartel;
    private String diaCompleto;
    private String manana;
    private String tarde;
    private String porHoras;
    private LocalDate sabado;

    @BeforeEach
    void preparar() throws Exception {
        AUTH.olvidarFallos();
        activarReservas(entidadA);
        activarReservas(entidadB);
        gestorA = personaCon(entidadA, "RESERVAS:EDITAR", "CENSO:EDITAR");
        gestorB = personaCon(entidadB, "RESERVAS:EDITAR", "CENSO:EDITAR");
        cuartel = crear(gestorA, ESPACIOS, """
                {"nombre": "Cuartel %s", "normas": "Dejarlo limpio.", "aforo": 80}""".formatted(sufijo()));
        diaCompleto = JsonPath.read(cuerpo(gestorA.hacer(get(ESPACIOS + "/" + cuartel))), "$.franjas[0].id");
        manana = crear(gestorA, ESPACIOS + "/" + cuartel + "/franjas", franja("Mañana", "MEDIO_DIA", "09:00", "14:00",
                null, null, "20.00"));
        tarde = crear(gestorA, ESPACIOS + "/" + cuartel + "/franjas", franja("Tarde", "MEDIO_DIA", "16:00", "21:00",
                null, null, "20.00"));
        porHoras = crear(gestorA, ESPACIOS + "/" + cuartel + "/franjas", franja("Por horas", "HORAS", "10:00", "22:00",
                1, 4, "5.00"));
        sabado = LocalDate.now(MADRID).plusDays(7);
        while (sabado.getDayOfWeek() != DayOfWeek.SATURDAY) {
            sabado = sabado.plusDays(1);
        }
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void unaMananaAprobadaEmiteReciboOcupaElCalendarioYNoAdmiteOtraEncima() throws Exception {
        String hermano = crearHermano(gestorA, "Ana");
        Navegador ana = hermanoCon(entidadA, hermano);
        String reserva = pedir(ana, manana, sabado, null, null);
        String vista = cuerpo(ana.hacer(get(PORTAL + "/mias")));
        assertThat((List<String>) JsonPath.read(vista, "$[*].estado")).containsExactly("PENDIENTE");
        assertThat((Double) JsonPath.read(vista, "$[0].importe")).isEqualTo(20.0);

        MvcResult aprobada = gestorA.hacerConCsrf(json(post(SOLICITUDES + "/" + reserva + "/aprobar"),
                "{\"version\": 0}"));
        assertThat(estado(aprobada)).as(cuerpo(aprobada)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(aprobada), "$.estado")).isEqualTo("APROBADA");
        assertThat((String) JsonPath.read(cuerpo(aprobada), "$.hermanoNombre")).isEqualTo("Ana Prueba");

        // Recibo de tipo RESERVA a nombre de la hermana, por ventanilla (sin mandato).
        UUID recibo = jdbc.queryForObject("SELECT recibo_id FROM reserva WHERE id = ?", UUID.class, UUID.fromString(reserva));
        assertThat(jdbc.queryForObject("SELECT tipo || ':' || importe || ':' || forma_pago || ':' || estado FROM recibo WHERE id = ?",
                String.class, recibo)).isEqualTo("RESERVA:20.00:VENTANILLA:PENDIENTE");
        assertThat(jdbc.queryForObject("SELECT hermano_id FROM recibo WHERE id = ?", UUID.class, recibo))
                .isEqualTo(UUID.fromString(hermano));

        // Evento «ocupado» sin datos de quien reserva.
        var evento = jdbc.queryForMap("SELECT titulo, descripcion, origen, visibilidad FROM evento WHERE origen_id = ?",
                UUID.fromString(reserva));
        assertThat(evento.get("titulo")).asString().endsWith(": ocupado").doesNotContain("Ana");
        assertThat(evento.get("descripcion")).isNull();
        assertThat(evento.get("origen")).isEqualTo("RESERVA");
        assertThat(evento.get("visibilidad")).isEqualTo("TODOS");
        assertThat(correos("reserva-aprobada")).isEqualTo(1);

        // Su cobro en efectivo se apunta en la categoría de sistema «Reservas de espacios».
        Navegador tesorero = personaCon(entidadA, "TESORERIA:EDITAR");
        MvcResult cobro = tesorero.hacerConCsrf(json(post("/api/tesoreria/recibos/" + recibo + "/cobros"),
                "{\"medio\": \"EFECTIVO\", \"version\": 0}"));
        assertThat(estado(cobro)).as(cuerpo(cobro)).isEqualTo(200);
        assertThat(jdbc.queryForObject("""
                SELECT cat.sistema FROM movimiento m JOIN categoria_movimiento cat ON cat.id = m.categoria_id
                 JOIN cobro c ON c.id = m.cobro_id WHERE c.recibo_id = ?""", String.class, recibo)).isEqualTo("RESERVAS");

        // La ocupación del portal dice el tramo, no de quién.
        Navegador luis = hermanoCon(entidadA, crearHermano(gestorA, "Luis"));
        String ocupacion = cuerpo(luis.hacer(get(PORTAL + "/espacios/" + cuartel + "/ocupacion?desde=" + sabado
                + "&hasta=" + sabado)));
        assertThat(ocupacion).doesNotContain("Ana").doesNotContain(hermano);
        assertThat((List<String>) JsonPath.read(ocupacion, "$[*].horaInicio")).containsExactly("09:00:00");

        // Encima: ni la misma mañana ni el día completo; la tarde (contigua) sí.
        assertThat(error(pedirResultado(luis, manana, sabado, null, null))).isEqualTo("ocupado");
        assertThat(error(pedirResultado(luis, diaCompleto, sabado, null, null))).isEqualTo("ocupado");
        assertThat(error(pedirResultado(luis, porHoras, sabado.plusDays(2), "13:00", 2))).isNull();
        pedir(luis, tarde, sabado, null, null);
    }

    @Test
    void dosPendientesDelMismoTramoSoloUnaSeAprueba() throws Exception {
        String r1 = pedir(hermanoCon(entidadA, crearHermano(gestorA, "Uno")), manana, sabado, null, null);
        String r2 = pedir(hermanoCon(entidadA, crearHermano(gestorA, "Dos")), diaCompleto, sabado, null, null);
        assertThat(estado(aprobar(gestorA, r1, 0))).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(cuerpo(gestorA.hacer(get(SOLICITUDES + "/" + r2))), "$.chocaConAprobada"))
                .isTrue();
        assertThat(error(aprobar(gestorA, r2, 0))).isEqualTo("ocupado");
        assertThat(jdbc.queryForObject("SELECT estado FROM reserva WHERE id = ?", String.class, UUID.fromString(r2)))
                .isEqualTo("PENDIENTE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evento WHERE origen_id = ?", Long.class,
                UUID.fromString(r2))).isZero();
    }

    @Test
    void dosAprobacionesSimultaneasDelMismoTramoSoloUnaGana() throws Exception {
        String r1 = pedir(hermanoCon(entidadA, crearHermano(gestorA, "Uno")), diaCompleto, sabado, null, null);
        String r2 = pedir(hermanoCon(entidadA, crearHermano(gestorA, "Dos")), manana, sabado, null, null);
        Navegador otroGestor = personaCon(entidadA, "RESERVAS:EDITAR");
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        try {
            List<Callable<MvcResult>> tareas = List.of(() -> {
                salida.await();
                return aprobar(gestorA, r1, 0);
            }, () -> {
                salida.await();
                return aprobar(otroGestor, r2, 0);
            });
            List<Future<MvcResult>> futuros = new ArrayList<>();
            tareas.forEach(t -> futuros.add(hilos.submit(t)));
            salida.countDown();
            List<Integer> estados = new ArrayList<>();
            for (Future<MvcResult> f : futuros) {
                estados.add(estado(f.get()));
            }
            assertThat(estados).containsExactlyInAnyOrder(200, 409);
        } finally {
            hilos.shutdownNow();
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM reserva WHERE espacio_id = ? AND estado = 'APROBADA'""", Long.class,
                UUID.fromString(cuartel))).isEqualTo(1L);
    }

    @Test
    void laBaseDeDatosNoDejaDosAprobadasSolapadasAunqueSeSalteElServicio() throws Exception {
        String r1 = pedir(hermanoCon(entidadA, crearHermano(gestorA, "Uno")), diaCompleto, sabado, null, null);
        String r2 = pedir(hermanoCon(entidadA, crearHermano(gestorA, "Dos")), tarde, sabado, null, null);
        String aprobar = "UPDATE reserva SET estado = 'APROBADA', resuelta = now() WHERE id = ?";
        jdbc.update(aprobar, UUID.fromString(r1));
        assertThatThrownBy(() -> jdbc.update(aprobar, UUID.fromString(r2)))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ex_reserva_aprobada_solape");
    }

    // --- Reglas al pedir -------------------------------------------------------------------------

    @Test
    void validaAntelacionDiaHorasAforoNormasYLimite() throws Exception {
        String hermano = crearHermano(gestorA, "Eva");
        Navegador eva = hermanoCon(entidadA, hermano);
        LocalDate hoy = LocalDate.now(MADRID);
        assertThat(campo(pedirResultado(eva, manana, hoy, null, null))).isEqualTo("fecha");
        assertThat(campo(pedirResultado(eva, manana, hoy.plusDays(181), null, null))).isEqualTo("fecha");
        // La franja solo los lunes: un sábado no vale.
        String lunes = crear(gestorA, ESPACIOS + "/" + cuartel + "/franjas", """
                {"nombre": "Lunes", "tipo": "DIA_COMPLETO", "dias": [1]}""");
        assertThat(campo(pedirResultado(eva, lunes, sabado, null, null))).isEqualTo("fecha");
        // Por horas: inicio, horas, ventana y tramos de 15 minutos.
        assertThat(campo(pedirResultado(eva, porHoras, sabado, null, 2))).isEqualTo("horaInicio");
        assertThat(campo(pedirResultado(eva, porHoras, sabado, "10:00", null))).isEqualTo("horas");
        assertThat(campo(pedirResultado(eva, porHoras, sabado, "10:00", 5))).isEqualTo("horas");
        assertThat(campo(pedirResultado(eva, porHoras, sabado, "20:00", 3))).isEqualTo("horaInicio");
        assertThat(campo(pedirResultado(eva, porHoras, sabado, "09:00", 1))).isEqualTo("horaInicio");
        assertThat(campo(pedirResultado(eva, porHoras, sabado, "10:10", 1))).isEqualTo("horaInicio");
        // Aforo y normas.
        assertThat(campo(eva.hacerConCsrf(json(post(PORTAL), solicitud(manana, sabado, null, null, 81, true)))))
                .isEqualTo("personas");
        assertThat(campo(eva.hacerConCsrf(json(post(PORTAL), solicitud(manana, sabado, null, null, null, false)))))
                .isEqualTo("aceptaNormas");
        // El importe por horas lo calcula el servidor: 3 h × 5 €.
        String r = pedir(eva, porHoras, sabado, "10:15", 3);
        assertThat(jdbc.queryForObject("SELECT importe FROM reserva WHERE id = ?", BigDecimal.class, UUID.fromString(r)))
                .isEqualByComparingTo("15.00");
        // Como mucho 5 pendientes.
        for (int i = 1; i <= 4; i++) {
            pedir(eva, diaCompleto, sabado.plusDays(7L * i), null, null);
        }
        assertThat(error(pedirResultado(eva, diaCompleto, sabado.plusDays(35), null, null)))
                .isEqualTo("limite_alcanzado");
        // Archivado: ya no se ofrece.
        assertThat(estado(gestorA.hacerConCsrf(post(ESPACIOS + "/" + cuartel + "/archivar")))).isEqualTo(200);
        assertThat(estado(pedirResultado(hermanoCon(entidadA, crearHermano(gestorA, "Otro")), manana, sabado, null,
                null))).isEqualTo(404);
    }

    @Test
    void sinFichaOConLaFichaDeBajaNoSePide() throws Exception {
        Navegador sinFicha = personaCon(entidadA);
        assertThat(error(pedirResultado(sinFicha, manana, sabado, null, null))).isEqualTo("sin_ficha");
        assertThat(error(sinFicha.hacer(get(PORTAL + "/mias")))).isEqualTo("sin_ficha");
        String hermano = crearHermano(gestorA, "Baja");
        Navegador baja = hermanoCon(entidadA, hermano);
        jdbc.update("UPDATE hermano SET estado = 'BAJA' WHERE id = ?", UUID.fromString(hermano));
        assertThat(error(pedirResultado(baja, manana, sabado, null, null))).isEqualTo("sin_ficha");
    }

    // --- Resolver --------------------------------------------------------------------------------

    @Test
    void rechazarYCancelarAvisanYDeshacenEventoYRecibo() throws Exception {
        Navegador ana = hermanoCon(entidadA, crearHermano(gestorA, "Ana"));
        String r1 = pedir(ana, manana, sabado, null, null);
        assertThat(campo(gestorA.hacerConCsrf(json(post(SOLICITUDES + "/" + r1 + "/rechazar"), "{\"version\": 0}"))))
                .isEqualTo("motivo");
        assertThat(error(gestorA.hacerConCsrf(json(post(SOLICITUDES + "/" + r1 + "/rechazar"),
                "{\"version\": 7, \"motivo\": \"Ese día hay cabildo\"}")))).isEqualTo("conflicto");
        MvcResult rechazada = gestorA.hacerConCsrf(json(post(SOLICITUDES + "/" + r1 + "/rechazar"),
                "{\"version\": 0, \"motivo\": \"Ese día hay cabildo\"}"));
        assertThat((String) JsonPath.read(cuerpo(rechazada), "$.estado")).isEqualTo("RECHAZADA");
        assertThat(error(aprobar(gestorA, r1, 1))).isEqualTo("solicitud_resuelta");
        assertThat(correos("reserva-rechazada")).isEqualTo(1);

        String r2 = pedir(ana, tarde, sabado, null, null);
        aprobar(gestorA, r2, 0);
        UUID recibo = jdbc.queryForObject("SELECT recibo_id FROM reserva WHERE id = ?", UUID.class, UUID.fromString(r2));
        assertThat(error(gestorA.hacerConCsrf(json(post(SOLICITUDES + "/" + r2 + "/cancelar"), "{\"version\": 1}"))))
                .isEqualTo("validacion");
        MvcResult cancelada = gestorA.hacerConCsrf(json(post(SOLICITUDES + "/" + r2 + "/cancelar"),
                "{\"version\": 1, \"motivo\": \"Obras en el cuartel\"}"));
        assertThat(estado(cancelada)).as(cuerpo(cancelada)).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(cuerpo(cancelada), "$.reciboPorRevisar")).isFalse();
        assertThat(jdbc.queryForObject("SELECT estado FROM recibo WHERE id = ?", String.class, recibo)).isEqualTo("ANULADO");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evento WHERE origen_id = ?", Long.class,
                UUID.fromString(r2))).isZero();
        assertThat(correos("reserva-cancelada")).isEqualTo(1);
        // El tramo vuelve a estar libre.
        pedir(ana, tarde, sabado, null, null);
    }

    @Test
    void cancelarConElReciboCobradoLoDejaParaTesoreriaYSinCosteNoEmiteRecibo() throws Exception {
        Navegador ana = hermanoCon(entidadA, crearHermano(gestorA, "Ana"));
        String r1 = pedir(ana, manana, sabado, null, null);
        aprobar(gestorA, r1, 0);
        UUID recibo = jdbc.queryForObject("SELECT recibo_id FROM reserva WHERE id = ?", UUID.class, UUID.fromString(r1));
        jdbc.update("UPDATE recibo SET estado = 'COBRADO', importe_cobrado = importe WHERE id = ?", recibo);
        MvcResult cancelada = gestorA.hacerConCsrf(json(post(SOLICITUDES + "/" + r1 + "/cancelar"),
                "{\"version\": 1, \"motivo\": \"Obras\"}"));
        assertThat((Boolean) JsonPath.read(cuerpo(cancelada), "$.reciboPorRevisar")).isTrue();
        assertThat(jdbc.queryForObject("SELECT estado FROM recibo WHERE id = ?", String.class, recibo)).isEqualTo("COBRADO");
        // E8: la marca queda guardada, se filtra y Tesorería la quita (repetirlo no cambia nada).
        assertThat((List<String>) JsonPath.read(cuerpo(gestorA.hacer(get(SOLICITUDES + "?reciboPorRevisar=true"))),
                "$.elementos[*].id")).containsExactly(r1);
        Navegador lector = personaCon(entidadA, "RESERVAS:VER");
        assertThat(estado(lector.hacerConCsrf(post(SOLICITUDES + "/" + r1 + "/recibo-revisado")))).isEqualTo(403);
        assertThat(estado(gestorB.hacerConCsrf(post(SOLICITUDES + "/" + r1 + "/recibo-revisado")))).isEqualTo(404);
        MvcResult revisado = gestorA.hacerConCsrf(post(SOLICITUDES + "/" + r1 + "/recibo-revisado"));
        assertThat((Boolean) JsonPath.read(cuerpo(revisado), "$.reciboPorRevisar")).isFalse();
        assertThat(estado(gestorA.hacerConCsrf(post(SOLICITUDES + "/" + r1 + "/recibo-revisado")))).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(cuerpo(gestorA.hacer(get(SOLICITUDES + "?reciboPorRevisar=true"))),
                "$.elementos[*].id")).isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM auditoria WHERE accion = 'reserva.recibo_revisado' AND recurso_id = ?""",
                Long.class, r1)).isEqualTo(1L);

        String r2 = pedir(ana, tarde, sabado, null, null);
        MvcResult gratis = gestorA.hacerConCsrf(json(post(SOLICITUDES + "/" + r2 + "/aprobar"),
                "{\"version\": 0, \"sinCoste\": true}"));
        assertThat((Boolean) JsonPath.read(cuerpo(gratis), "$.sinCoste")).isTrue();
        assertThat(jdbc.queryForObject("SELECT recibo_id FROM reserva WHERE id = ?", UUID.class, UUID.fromString(r2)))
                .isNull();
        // E8: la auditoría deja constancia de lo que no se cobró.
        assertThat(jdbc.queryForObject("""
                SELECT detalle ->> 'sinCoste' || ':' || (detalle ->> 'importeNoCobrado') FROM auditoria
                 WHERE accion = 'reserva.aprobar' AND recurso_id = ?""", String.class, r2))
                .isEqualTo("true:20.00");
    }

    @Test
    void elHermanoSoloCancelaSusPendientes() throws Exception {
        Navegador ana = hermanoCon(entidadA, crearHermano(gestorA, "Ana"));
        Navegador luis = hermanoCon(entidadA, crearHermano(gestorA, "Luis"));
        String r1 = pedir(ana, manana, sabado, null, null);
        assertThat(estado(luis.hacerConCsrf(post(PORTAL + "/" + r1 + "/cancelar")))).isEqualTo(404);
        assertThat(cuerpo(luis.hacer(get(PORTAL + "/mias")))).doesNotContain(r1);
        String r2 = pedir(ana, tarde, sabado, null, null);
        aprobar(gestorA, r2, 0);
        assertThat(error(ana.hacerConCsrf(post(PORTAL + "/" + r2 + "/cancelar")))).isEqualTo("solicitud_resuelta");
        MvcResult cancelada = ana.hacerConCsrf(post(PORTAL + "/" + r1 + "/cancelar"));
        assertThat((String) JsonPath.read(cuerpo(cancelada), "$.estado")).isEqualTo("CANCELADA");
    }

    @Test
    void unEspacioOFranjaConReservasNoSeBorra() throws Exception {
        pedir(hermanoCon(entidadA, crearHermano(gestorA, "Ana")), manana, sabado, null, null);
        assertThat(error(gestorA.hacerConCsrf(delete(ESPACIOS + "/" + cuartel + "/franjas/" + manana))))
                .isEqualTo("en_uso");
        assertThat(error(gestorA.hacerConCsrf(delete(ESPACIOS + "/" + cuartel)))).isEqualTo("en_uso");
        // Una franja sin reservas sí.
        assertThat(estado(gestorA.hacerConCsrf(delete(ESPACIOS + "/" + cuartel + "/franjas/" + tarde)))).isEqualTo(204);
    }

    @Test
    void elEventoDeUnaReservaNoSeTocaDesdeElCalendario() throws Exception {
        String r = pedir(hermanoCon(entidadA, crearHermano(gestorA, "Ana")), manana, sabado, null, null);
        aprobar(gestorA, r, 0);
        UUID evento = jdbc.queryForObject("SELECT evento_id FROM reserva WHERE id = ?", UUID.class, UUID.fromString(r));
        Navegador calendario = personaCon(entidadA, "CALENDARIO:EDITAR");
        assertThat(error(calendario.hacerConCsrf(delete("/api/calendario/eventos/" + evento))))
                .isEqualTo("gestionado_por_reserva");
    }

    // --- Permisos, módulo y acceso cruzado -------------------------------------------------------

    @Test
    void conVerSoloLeeYSinPermisoNada() throws Exception {
        String r = pedir(hermanoCon(entidadA, crearHermano(gestorA, "Ana")), manana, sabado, null, null);
        Navegador lector = personaCon(entidadA, "RESERVAS:VER");
        assertThat(estado(lector.hacer(get(SOLICITUDES)))).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(lector.hacer(get(SOLICITUDES + "/pendientes"))), "$.pendientes"))
                .isEqualTo(1);
        assertThat(estado(aprobar(lector, r, 0))).isEqualTo(403);
        Navegador nadie = personaCon(entidadA, "CENSO:VER");
        assertThat(estado(nadie.hacer(get(SOLICITUDES)))).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT estado FROM reserva WHERE id = ?", String.class, UUID.fromString(r)))
                .isEqualTo("PENDIENTE");
    }

    @Test
    void conElModuloApagadoNiElPortalNiLaGestionExisten() throws Exception {
        Navegador ana = hermanoCon(entidadA, crearHermano(gestorA, "Ana"));
        jdbc.update("DELETE FROM entidad_modulo WHERE entidad_id = ? AND modulo = 'RESERVAS'", entidadA);
        assertThat(estado(ana.hacer(get(PORTAL + "/espacios")))).isEqualTo(404);
        assertThat(estado(pedirResultado(ana, manana, sabado, null, null))).isEqualTo(404);
        assertThat(estado(gestorA.hacer(get(SOLICITUDES)))).isEqualTo(404);
    }

    @Test
    void otraEntidadNoVeNiResuelveNiPideLoDeA() throws Exception {
        String r = pedir(hermanoCon(entidadA, crearHermano(gestorA, "Ana")), manana, sabado, null, null);
        assertThat(estado(gestorB.hacer(get(SOLICITUDES + "/" + r)))).isEqualTo(404);
        assertThat(estado(aprobar(gestorB, r, 0))).isEqualTo(404);
        assertThat(estado(gestorB.hacerConCsrf(json(post(SOLICITUDES + "/" + r + "/rechazar"),
                "{\"version\": 0, \"motivo\": \"x\"}")))).isEqualTo(404);
        assertThat(cuerpo(gestorB.hacer(get(SOLICITUDES)))).doesNotContain(r);
        Navegador deB = hermanoCon(entidadB, crearHermano(gestorB, "Bea"));
        assertThat(estado(pedirResultado(deB, manana, sabado, null, null))).isEqualTo(404);
        assertThat(estado(deB.hacer(get(PORTAL + "/espacios/" + cuartel + "/ocupacion?desde=" + sabado + "&hasta="
                + sabado)))).isEqualTo(404);
        assertThat(cuerpo(deB.hacer(get(PORTAL + "/espacios")))).doesNotContain(cuartel);
        assertThat(estado(deB.hacerConCsrf(post(PORTAL + "/" + r + "/cancelar")))).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT estado FROM reserva WHERE id = ?", String.class, UUID.fromString(r)))
                .isEqualTo("PENDIENTE");
    }

    // --- Estabilización E8 ------------------------------------------------------------------------

    @Test
    void elLimiteDePendientesAguantaPeticionesSimultaneasAEspaciosDistintos() throws Exception {
        Persona persona = personaDeLaFicha(entidadA, crearHermano(gestorA, "Eva"));
        Navegador eva = entrar(persona, entidadA);
        Navegador evaEnElMovil = entrar(persona, entidadA);
        for (int i = 1; i <= ReservasService.MAX_PENDIENTES_POR_HERMANO - 1; i++) {
            pedir(eva, diaCompleto, sabado.plusDays(7L * i), null, null);
        }
        String salon = crear(gestorA, ESPACIOS, """
                {"nombre": "Salón %s"}""".formatted(sufijo()));
        String diaSalon = JsonPath.read(cuerpo(gestorA.hacer(get(ESPACIOS + "/" + salon))), "$.franjas[0].id");
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        try {
            Future<MvcResult> uno = hilos.submit(() -> {
                salida.await();
                return eva.hacerConCsrf(json(post(PORTAL), solicitud(diaCompleto, sabado, null, null, null, true)));
            });
            Future<MvcResult> dos = hilos.submit(() -> {
                salida.await();
                return evaEnElMovil.hacerConCsrf(json(post(PORTAL), solicitudEn(salon, diaSalon, sabado, null, null, null,
                        true)));
            });
            salida.countDown();
            assertThat(List.of(estado(uno.get()), estado(dos.get()))).containsExactlyInAnyOrder(201, 409);
        } finally {
            hilos.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reserva WHERE entidad_id = ? AND estado = 'PENDIENTE'",
                Long.class, entidadA)).isEqualTo((long) ReservasService.MAX_PENDIENTES_POR_HERMANO);
    }

    @Test
    void lasPendientesVencidasNoCuentanNiSeAprueban() throws Exception {
        String hermano = crearHermano(gestorA, "Eva");
        Navegador eva = hermanoCon(entidadA, hermano);
        List<String> pedidas = new ArrayList<>();
        for (int i = 0; i < ReservasService.MAX_PENDIENTES_POR_HERMANO; i++) {
            pedidas.add(pedir(eva, diaCompleto, sabado.plusDays(7L * i), null, null));
        }
        jdbc.update("UPDATE reserva SET fecha = current_date - 1 WHERE id = ?", UUID.fromString(pedidas.getFirst()));
        MvcResult vencida = aprobar(gestorA, pedidas.getFirst(), 0);
        assertThat(error(vencida)).isEqualTo("reserva_no_aprobable");
        assertThat(estado(vencida)).isEqualTo(409);
        // Ya no cuenta para el límite: puede pedir otra.
        pedir(eva, diaCompleto, sabado.plusDays(70), null, null);

        // Espacio archivado.
        assertThat(estado(gestorA.hacerConCsrf(post(ESPACIOS + "/" + cuartel + "/archivar")))).isEqualTo(200);
        assertThat(error(aprobar(gestorA, pedidas.get(1), 0))).isEqualTo("reserva_no_aprobable");
        assertThat(estado(gestorA.hacerConCsrf(post(ESPACIOS + "/" + cuartel + "/recuperar")))).isEqualTo(200);
        // Hermano de baja: ni recibo ni evento.
        jdbc.update("UPDATE hermano SET estado = 'BAJA' WHERE id = ?", UUID.fromString(hermano));
        assertThat(error(aprobar(gestorA, pedidas.get(1), 0))).isEqualTo("reserva_no_aprobable");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recibo WHERE hermano_id = ?", Long.class,
                UUID.fromString(hermano))).isZero();
        assertThat(jdbc.queryForObject("SELECT estado FROM reserva WHERE id = ?", String.class,
                UUID.fromString(pedidas.get(1)))).isEqualTo("PENDIENTE");
    }

    @Test
    void lasHorasQueNoExistenOSeRepitenPorElCambioDeHoraSeRechazan() throws Exception {
        jdbc.update("UPDATE espacio SET antelacion_max_dias = 400 WHERE id = ?", UUID.fromString(cuartel));
        String madrugada = crear(gestorA, ESPACIOS + "/" + cuartel + "/franjas", franja("Madrugada", "HORAS", "00:00",
                "06:00", 1, 2, "5.00"));
        Navegador eva = hermanoCon(entidadA, crearHermano(gestorA, "Eva"));
        LocalDate marzo = ultimoDomingo(3);
        LocalDate octubre = ultimoDomingo(10);
        assertThat(campo(pedirResultado(eva, madrugada, marzo, "02:00", 1))).isEqualTo("horaInicio");
        assertThat(campo(pedirResultado(eva, madrugada, marzo, "01:00", 1))).isEqualTo("horaInicio");
        assertThat(campo(pedirResultado(eva, madrugada, octubre, "02:15", 1))).isEqualTo("horaInicio");
        assertThat(campo(pedirResultado(eva, madrugada, octubre, "01:00", 1))).isEqualTo("horaInicio");
        // Fuera de la hora del cambio, ese mismo día sí.
        pedir(eva, madrugada, marzo, "04:00", 1);
    }

    @Test
    void conAntelacionCeroNoSePideUnaHoraQueYaHaPasado() throws Exception {
        jdbc.update("UPDATE espacio SET antelacion_min_dias = 0 WHERE id = ?", UUID.fromString(cuartel));
        String madrugada = crear(gestorA, ESPACIOS + "/" + cuartel + "/franjas", franja("Madrugada", "HORAS", "00:00",
                "06:00", 1, 2, "5.00"));
        Navegador eva = hermanoCon(entidadA, crearHermano(gestorA, "Eva"));
        assertThat(campo(pedirResultado(eva, madrugada, LocalDate.now(MADRID), "00:00", 1))).isEqualTo("horaInicio");
    }

    @Test
    void losBordesDeLaAntelacionSeRespetan() throws Exception {
        Navegador eva = hermanoCon(entidadA, crearHermano(gestorA, "Eva"));
        LocalDate hoy = LocalDate.now(MADRID);
        assertThat(campo(pedirResultado(eva, diaCompleto, hoy.plusDays(1), null, null))).isEqualTo("fecha");
        pedir(eva, diaCompleto, hoy.plusDays(2), null, null);
        pedir(eva, diaCompleto, hoy.plusDays(180), null, null);
    }

    @Test
    void elAvisoVaAQuienTieneHoyElAccesoYGuardaLaHuellaDeLasNormas() throws Exception {
        String hermano = crearHermano(gestorA, "Ana");
        Navegador ana = hermanoCon(entidadA, hermano);
        String r = pedir(ana, manana, sabado, null, null);
        assertThat(jdbc.queryForObject("SELECT normas_sha256 FROM reserva WHERE id = ?", String.class,
                UUID.fromString(r))).hasSize(64);
        // Se desvincula su acceso: la resolución sigue adelante, pero el aviso no va a quien ya no tiene la ficha.
        jdbc.update("UPDATE membresia SET hermano_id = NULL WHERE hermano_id = ?", UUID.fromString(hermano));
        MvcResult rechazada = gestorA.hacerConCsrf(json(post(SOLICITUDES + "/" + r + "/rechazar"),
                "{\"version\": 0, \"motivo\": \"Cabildo\"}"));
        assertThat(estado(rechazada)).isEqualTo(200);
        assertThat(correos("reserva-rechazada")).isZero();
    }

    @Test
    void unNombreDeEspacioAntiguoConSaltoDeLineaNoImpideResolver() throws Exception {
        String r = pedir(hermanoCon(entidadA, crearHermano(gestorA, "Ana")), manana, sabado, null, null);
        jdbc.update("UPDATE espacio SET nombre = 'Cuartel' || chr(10) || 'viejo' WHERE id = ?", UUID.fromString(cuartel));
        MvcResult aprobada = aprobar(gestorA, r, 0);
        assertThat(estado(aprobada)).as(cuerpo(aprobada)).isEqualTo(200);
        assertThat(correos("reserva-aprobada")).isZero();
    }

    @Test
    void otraEntidadNiCancelaUnaAprobadaDeANiPideSuFranjaConUnEspacioPropio() throws Exception {
        String r = pedir(hermanoCon(entidadA, crearHermano(gestorA, "Ana")), manana, sabado, null, null);
        aprobar(gestorA, r, 0);
        assertThat(estado(gestorB.hacerConCsrf(json(post(SOLICITUDES + "/" + r + "/cancelar"),
                "{\"version\": 1, \"motivo\": \"x\"}")))).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT estado FROM reserva WHERE id = ?", String.class, UUID.fromString(r)))
                .isEqualTo("APROBADA");
        String salaB = crear(gestorB, ESPACIOS, """
                {"nombre": "Sala B %s"}""".formatted(sufijo()));
        Navegador bea = hermanoCon(entidadB, crearHermano(gestorB, "Bea"));
        MvcResult ajena = bea.hacerConCsrf(json(post(PORTAL), solicitudEn(salaB, manana, sabado, null, null, null,
                true)));
        assertThat(campo(ajena)).isEqualTo("franjaId");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reserva WHERE entidad_id = ?", Long.class, entidadB))
                .isZero();
    }

    private static LocalDate ultimoDomingo(int mes) {
        LocalDate hoy = LocalDate.now(MADRID);
        LocalDate dia = hoy.withMonth(mes).withDayOfMonth(1).plusMonths(1).minusDays(1);
        while (dia.getDayOfWeek() != DayOfWeek.SUNDAY) {
            dia = dia.minusDays(1);
        }
        return dia.isAfter(hoy.plusDays(2)) ? dia : ultimoDomingoDelAnio(hoy.getYear() + 1, mes);
    }

    private static LocalDate ultimoDomingoDelAnio(int anio, int mes) {
        LocalDate dia = LocalDate.of(anio, mes, 1).plusMonths(1).minusDays(1);
        while (dia.getDayOfWeek() != DayOfWeek.SUNDAY) {
            dia = dia.minusDays(1);
        }
        return dia;
    }

    // --- Apoyo -----------------------------------------------------------------------------------

    private static String sufijo() {
        return UUID.randomUUID().toString().substring(0, 6);
    }

    private void activarReservas(UUID entidad) {
        jdbc.update("""
                INSERT INTO entidad_modulo (id, entidad_id, modulo, activo) VALUES (?, ?, 'RESERVAS', true)
                ON CONFLICT DO NOTHING""", UUID.randomUUID(), entidad);
    }

    private static String franja(String nombre, String tipo, String inicio, String fin, Integer durMin, Integer durMax,
            String coste) {
        return """
                {"nombre": "%s", "tipo": "%s", "horaInicio": "%s", "horaFin": "%s", "duracionMinHoras": %s,
                 "duracionMaxHoras": %s, "dias": [1,2,3,4,5,6,7], "coste": %s}"""
                .formatted(nombre, tipo, inicio, fin, durMin, durMax, coste);
    }

    private String solicitud(String franja, LocalDate fecha, String hora, Integer horas, Integer personas,
            boolean acepta) {
        return solicitudEn(cuartel, franja, fecha, hora, horas, personas, acepta);
    }

    private static String solicitudEn(String espacio, String franja, LocalDate fecha, String hora, Integer horas,
            Integer personas, boolean acepta) {
        return """
                {"espacioId": "%s", "franjaId": "%s", "fecha": "%s", "horaInicio": %s, "horas": %s,
                 "uso": "Comida de hermandad", "personas": %s, "aceptaNormas": %s}"""
                .formatted(espacio, franja, fecha, hora == null ? "null" : "\"" + hora + "\"", horas, personas, acepta);
    }

    private MvcResult pedirResultado(Navegador quien, String franja, LocalDate fecha, String hora, Integer horas)
            throws Exception {
        return quien.hacerConCsrf(json(post(PORTAL), solicitud(franja, fecha, hora, horas, null, true)));
    }

    private String pedir(Navegador quien, String franja, LocalDate fecha, String hora, Integer horas) throws Exception {
        MvcResult resultado = pedirResultado(quien, franja, fecha, hora, horas);
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(201);
        return JsonPath.read(cuerpo(resultado), "$.id");
    }

    private static MvcResult aprobar(Navegador quien, String reserva, long version) throws Exception {
        return quien.hacerConCsrf(json(post(SOLICITUDES + "/" + reserva + "/aprobar"),
                "{\"version\": " + version + "}"));
    }

    private static String crear(Navegador navegador, String ruta, String cuerpo) throws Exception {
        MvcResult resultado = navegador.hacerConCsrf(json(post(ruta), cuerpo));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(201);
        return JsonPath.read(cuerpo(resultado), "$.id");
    }

    private static String crearHermano(Navegador navegador, String nombre) throws Exception {
        return crear(navegador, "/api/censo/hermanos", """
                {"nombre": "%s", "apellido1": "Prueba"}""".formatted(nombre));
    }

    private Navegador hermanoCon(UUID entidad, String hermanoId) throws Exception {
        return entrar(personaDeLaFicha(entidad, hermanoId), entidad);
    }

    private Persona personaDeLaFicha(UUID entidad, String hermanoId) {
        Persona persona = Persona.nueva("Hermano " + hermanoId.substring(0, 8), "hermano");
        UUID usuario = datos.usuarioEn(persona, entidad);
        datos.perfil(usuario, entidad, "HERMANO");
        jdbc.update("UPDATE membresia SET hermano_id = ? WHERE usuario_id = ? AND entidad_id = ?",
                UUID.fromString(hermanoId), usuario, entidad);
        return persona;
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
        Persona persona = Persona.nueva("Persona " + codigo, "hermano");
        UUID usuario = datos.usuarioEn(persona, entidad);
        datos.perfil(usuario, entidad, codigo);
        return entrar(persona, entidad);
    }

    private long correos(String plantilla) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM auditoria WHERE accion = 'correo.encolar' AND entidad_id = ?
                   AND detalle ->> 'plantilla' = ?""", Long.class, entidadA, plantilla);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder peticion, String cuerpo) {
        return peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    private static int estado(MvcResult resultado) {
        return resultado.getResponse().getStatus();
    }

    private static String cuerpo(MvcResult resultado) throws Exception {
        return resultado.getResponse().getContentAsString();
    }

    private static String error(MvcResult resultado) throws Exception {
        String cuerpo = cuerpo(resultado);
        if (cuerpo.isBlank() || !cuerpo.contains("\"error\"")) {
            return null;
        }
        return JsonPath.read(cuerpo, "$.error");
    }

    private static String campo(MvcResult resultado) throws Exception {
        List<String> campos = JsonPath.read(cuerpo(resultado), "$..campo");
        return campos.isEmpty() ? null : campos.get(0);
    }
}

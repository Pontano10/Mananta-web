package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;
import es.mananta.comun.cifrado.Cifrador;
import es.mananta.comun.sepa.CalendarioTarget;

/** Libro de ingresos y gastos: cuentas, categorías, movimientos, apuntes automáticos y cierre de ejercicio (S33). */
class LibroIT extends PruebaAccesoCruzado {

    private static final String BASE = "/api/tesoreria";
    private static final String HERMANOS = "/api/censo/hermanos";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final LocalDate HOY = LocalDate.now(MADRID);
    private static final int EJERCICIO = HOY.getYear();
    private static final int ANTERIOR = EJERCICIO - 1;
    private static final String IBAN_ENTIDAD = "ES9121000418450200051332";
    private static final String IBAN_PADRE = "ES7921000813610123456789";

    @Autowired
    private Cifrador cifrador;

    private Navegador tesorero;
    private Navegador tesoreroB;

    @BeforeEach
    void tesoreros() throws Exception {
        AUTH.olvidarFallos();
        tesorero = personaCon(entidadA, "TESORERIA:EDITAR", "CENSO:EDITAR");
        tesoreroB = personaCon(entidadB, "TESORERIA:EDITAR", "CENSO:EDITAR");
    }

    // --- Cuentas y categorías ---------------------------------------------------------------------

    @Test
    void laPrimeraVezSeCreanCajaBancoYLasCategoriasIniciales() throws Exception {
        jdbc.update("UPDATE entidad SET iban_cifrado = ? WHERE id = ?", cifrador.cifrar(IBAN_ENTIDAD), entidadA);
        String cuentas = cuerpo(tesorero.hacer(get(BASE + "/cuentas")));
        assertThat(JsonPath.<List<String>>read(cuentas, "$[*].nombre")).containsExactly("Caja", "Banco");
        assertThat(JsonPath.<List<String>>read(cuentas, "$[*].uso")).containsExactly("EFECTIVO", "BANCO");
        assertThat((String) JsonPath.read(cuentas, "$[1].ibanEnmascarado")).isEqualTo("**** 1332");
        assertThat(cuentas).doesNotContain(IBAN_ENTIDAD);
        assertThat(jdbc.queryForObject("SELECT iban_cifrado FROM cuenta_tesoreria WHERE entidad_id = ? AND tipo = 'BANCO'",
                String.class, entidadA)).doesNotContain("1332");
        // Repetir no duplica.
        assertThat(JsonPath.<List<String>>read(cuerpo(tesorero.hacer(get(BASE + "/cuentas"))), "$[*].id")).hasSize(2);

        String categorias = cuerpo(tesorero.hacer(get(BASE + "/categorias-movimiento")));
        assertThat(JsonPath.<List<Object>>read(categorias, "$[*]")).hasSize(16);
        // Cuotas ordinarias, extraordinarias, gastos de devolución y reservas de espacios (S37) y donativos (S41).
        assertThat(JsonPath.<List<Object>>read(categorias, "$[?(@.sistema == true)]")).hasSize(5);
        assertThat(JsonPath.<List<String>>read(categorias, "$[?(@.tipo == 'GASTO')].nombre")).contains("Flores y cera");
    }

    @Test
    void lasCuentasYCategoriasSeEditanArchivanYNoSeRepiten() throws Exception {
        String caja = cuenta("Caja");
        MvcResult repetida = tesorero.hacerConCsrf(json(post(BASE + "/cuentas"), "{\"tipo\": \"BANCO\", \"nombre\": \"caja\"}"));
        assertThat(error(repetida)).isEqualTo("nombre_repetido");
        MvcResult mal = tesorero.hacerConCsrf(json(post(BASE + "/cuentas"),
                "{\"tipo\": \"BANCO\", \"nombre\": \"Otro banco\", \"iban\": \"ES00 1234\"}"));
        assertThat(estado(mal)).isEqualTo(422);

        MvcResult nueva = tesorero.hacerConCsrf(json(post(BASE + "/cuentas"),
                "{\"tipo\": \"BANCO\", \"nombre\": \"Caja Rural\", \"iban\": \"" + IBAN_PADRE + "\", \"uso\": \"BANCO\"}"));
        assertThat(estado(nueva)).as(cuerpo(nueva)).isEqualTo(201);
        String rural = JsonPath.read(cuerpo(nueva), "$.id");
        // El uso pasa a la nueva: el Banco inicial ya se puede archivar.
        String banco = cuenta("Banco");
        assertThat(error(archivar(BASE + "/cuentas/" + caja, true))).isEqualTo("cuenta_en_uso");
        assertThat(estado(archivar(BASE + "/cuentas/" + banco, true))).isEqualTo(200);
        assertThat(error(archivar(BASE + "/cuentas/" + rural, true))).isEqualTo("cuenta_en_uso");

        String flores = categoria("Flores y cera");
        MvcResult renombrar = tesorero.hacerConCsrf(json(put(BASE + "/categorias-movimiento/" + flores),
                "{\"nombre\": \"Flores\", \"codigoPgc\": \"602\", \"version\": 0}"));
        assertThat(estado(renombrar)).as(cuerpo(renombrar)).isEqualTo(200);
        MvcResult tarde = tesorero.hacerConCsrf(json(put(BASE + "/categorias-movimiento/" + flores),
                "{\"nombre\": \"Flores y velas\", \"version\": 0}"));
        assertThat(error(tarde)).isEqualTo("conflicto");
        assertThat(error(archivar(BASE + "/categorias-movimiento/" + categoria("Cuotas ordinarias"), true)))
                .isEqualTo("categoria_sistema");
        assertThat(estado(archivar(BASE + "/categorias-movimiento/" + flores, true))).isEqualTo(200);
        MvcResult nuevaCat = tesorero.hacerConCsrf(json(post(BASE + "/categorias-movimiento"),
                "{\"tipo\": \"GASTO\", \"nombre\": \"Banda de música\"}"));
        assertThat(estado(nuevaCat)).as(cuerpo(nuevaCat)).isEqualTo(201);
        assertThat(error(tesorero.hacerConCsrf(json(post(BASE + "/categorias-movimiento"),
                "{\"tipo\": \"GASTO\", \"nombre\": \"banda de música\"}")))).isEqualTo("nombre_repetido");
    }

    // --- Movimientos y saldos ---------------------------------------------------------------------

    @Test
    void ingresosGastosYTraspasosCuadranLosSaldosAlCentimo() throws Exception {
        String caja = cuenta("Caja");
        String banco = cuenta("Banco");
        cambiarApertura(banco, "1000.00", null);
        crearMovimiento("INGRESO", hoy(), caja, null, categoria("Donativos"), "100.10", "Donativo anónimo");
        crearMovimiento("GASTO", hoy(), banco, null, categoria("Flores y cera"), "30.05", "Flores del altar");
        crearMovimiento("TRASPASO", hoy(), caja, banco, null, "50.00", "Ingreso de caja en el banco");

        String ejercicio = cuerpo(tesorero.hacer(get(BASE + "/ejercicios/" + EJERCICIO)));
        assertThat(importe(ejercicio, "$.ingresos")).isEqualByComparingTo("100.10");
        assertThat(importe(ejercicio, "$.gastos")).isEqualByComparingTo("30.05");
        assertThat(importe(ejercicio, "$.resultado")).isEqualByComparingTo("70.05");
        assertThat(importe(ejercicio, "$.saldos[?(@.nombre == 'Caja')].saldoFinal")).isEqualByComparingTo("50.10");
        assertThat(importe(ejercicio, "$.saldos[?(@.nombre == 'Banco')].saldoFinal")).isEqualByComparingTo("1019.95");
        assertThat(importe(ejercicio, "$.saldos[?(@.nombre == 'Banco')].inicial")).isEqualByComparingTo("1000.00");

        String libro = cuerpo(tesorero.hacer(get(BASE + "/movimientos")));
        assertThat((Integer) JsonPath.read(libro, "$.total")).isEqualTo(3);
        assertThat(importe(libro, "$.resultado")).isEqualByComparingTo("70.05");
        String soloCaja = cuerpo(tesorero.hacer(get(BASE + "/movimientos?cuenta=" + caja)));
        assertThat((Integer) JsonPath.read(soloCaja, "$.total")).isEqualTo(2);
        String texto = cuerpo(tesorero.hacer(get(BASE + "/movimientos?q=altar")));
        assertThat(JsonPath.<List<String>>read(texto, "$.elementos[*].concepto")).containsExactly("Flores del altar");
        String cuentas = cuerpo(tesorero.hacer(get(BASE + "/cuentas")));
        assertThat(importe(cuentas, "$[?(@.nombre == 'Banco')].saldo")).isEqualByComparingTo("1019.95");
    }

    @Test
    void validacionesDeUnMovimiento() throws Exception {
        String caja = cuenta("Caja");
        String gasto = categoria("Flores y cera");
        assertThat(estado(movimiento("GASTO", hoy(), caja, null, gasto, "0.00", "Nada"))).isEqualTo(422);
        assertThat(estado(movimiento("GASTO", hoy(), caja, null, gasto, "1.005", "Tres decimales"))).isEqualTo(422);
        assertThat(estado(movimiento("GASTO", HOY.plusDays(1).toString(), caja, null, gasto, "1.00", "Mañana")))
                .isEqualTo(422);
        assertThat(error(movimiento("INGRESO", hoy(), caja, null, gasto, "1.00", "Tipo cruzado")))
                .isEqualTo("categoria_no_valida");
        assertThat(estado(movimiento("TRASPASO", hoy(), caja, caja, null, "1.00", "A sí misma"))).isEqualTo(422);
        assertThat(estado(movimiento("GASTO", hoy(), caja, null, null, "1.00", "Sin categoría"))).isEqualTo(422);
        // Antes del ejercicio de apertura de la cuenta.
        assertThat(estado(movimiento("GASTO", ANTERIOR + "-06-01", caja, null, gasto, "1.00", "Antiguo"))).isEqualTo(422);
        String banco = cuenta("Banco");
        String otra = JsonPath.read(cuerpo(tesorero.hacerConCsrf(json(post(BASE + "/cuentas"),
                "{\"tipo\": \"CAJA\", \"nombre\": \"Caja chica\"}"))), "$.id");
        archivar(BASE + "/cuentas/" + otra, true);
        assertThat(error(movimiento("GASTO", hoy(), otra, null, gasto, "1.00", "Archivada"))).isEqualTo("cuenta_no_valida");
        assertThat(error(movimiento("TRASPASO", hoy(), banco, otra, null, "1.00", "Archivada"))).isEqualTo("cuenta_no_valida");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movimiento WHERE entidad_id = ?", Long.class, entidadA))
                .isZero();
    }

    @Test
    void unMovimientoManualSeEditaYBorraConSuVersionYQuedaAuditado() throws Exception {
        String caja = cuenta("Caja");
        String id = crearMovimiento("GASTO", hoy(), caja, null, categoria("Suministros"), "12.00", "Luz");
        MvcResult cambio = tesorero.hacerConCsrf(json(put(BASE + "/movimientos/" + id), cuerpoMovimiento("GASTO", hoy(),
                caja, null, categoria("Suministros"), "14.50", "Luz de noviembre", 0L)));
        assertThat(estado(cambio)).as(cuerpo(cambio)).isEqualTo(200);
        assertThat(importe(cuerpo(cambio), "$.importe")).isEqualByComparingTo("14.50");
        MvcResult viejo = tesorero.hacerConCsrf(json(put(BASE + "/movimientos/" + id), cuerpoMovimiento("GASTO", hoy(),
                caja, null, categoria("Suministros"), "1.00", "Otra", 0L)));
        assertThat(error(viejo)).isEqualTo("conflicto");
        assertThat(error(tesorero.hacerConCsrf(delete(BASE + "/movimientos/" + id + "?version=0")))).isEqualTo("conflicto");
        assertThat(estado(tesorero.hacerConCsrf(delete(BASE + "/movimientos/" + id + "?version=1")))).isEqualTo(204);
        assertThat(estado(tesorero.hacer(get(BASE + "/movimientos/" + id)))).isEqualTo(404);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion IN ('movimiento.crear', 'movimiento.modificar',
                'movimiento.borrar')""", Long.class, entidadA)).isEqualTo(3);
    }

    // --- Apuntes automáticos ----------------------------------------------------------------------

    @Test
    void cadaCobroDejaSuApunteYAnularloDejaUnaRectificacion() throws Exception {
        String recibo = reciboDe("Uno", "100.00");
        cobrar(recibo, "{\"importe\": 40.00, \"medio\": \"EFECTIVO\"}");
        cobrar(recibo, "{\"medio\": \"TRANSFERENCIA\"}");

        List<String> apuntes = jdbc.queryForList("""
                SELECT c.nombre || ':' || cat.nombre || ':' || m.importe || ':' || m.origen FROM movimiento m
                  JOIN cuenta_tesoreria c ON c.id = m.cuenta_id JOIN categoria_movimiento cat ON cat.id = m.categoria_id
                 WHERE m.entidad_id = ? ORDER BY m.importe""", String.class, entidadA);
        assertThat(apuntes).containsExactly("Caja:Cuotas extraordinarias:40.00:COBRO",
                "Banco:Cuotas extraordinarias:60.00:COBRO");

        String cobroEfectivo = jdbc.queryForObject("SELECT id::text FROM cobro WHERE recibo_id = ? AND medio = 'EFECTIVO'",
                String.class, UUID.fromString(recibo));
        MvcResult anular = tesorero.hacerConCsrf(json(post(BASE + "/cobros/" + cobroEfectivo + "/anulacion"),
                "{\"motivo\": \"Billete falso\"}"));
        assertThat(estado(anular)).as(cuerpo(anular)).isEqualTo(200);
        String rect = jdbc.queryForObject("""
                SELECT c.nombre || ':' || m.importe || ':' || m.fecha FROM movimiento m JOIN cuenta_tesoreria c ON c.id = m.cuenta_id
                 WHERE m.entidad_id = ? AND m.origen = 'RECTIFICACION'""", String.class, entidadA);
        assertThat(rect).isEqualTo("Caja:-40.00:" + HOY);

        String ejercicio = cuerpo(tesorero.hacer(get(BASE + "/ejercicios/" + EJERCICIO)));
        assertThat(importe(ejercicio, "$.ingresos")).isEqualByComparingTo("60.00");
        assertThat(importe(ejercicio, "$.saldos[?(@.nombre == 'Caja')].saldoFinal")).isEqualByComparingTo("0.00");

        // Un apunte automático no se toca a mano.
        String automatico = jdbc.queryForObject("SELECT id::text FROM movimiento WHERE entidad_id = ? AND origen = 'COBRO' LIMIT 1",
                String.class, entidadA);
        MvcResult tocar = tesorero.hacerConCsrf(json(put(BASE + "/movimientos/" + automatico), cuerpoMovimiento("INGRESO",
                hoy(), cuenta("Caja"), null, categoria("Donativos"), "1.00", "Cambio", 0L)));
        assertThat(error(tocar)).isEqualTo("movimiento_automatico");
        assertThat(error(tesorero.hacerConCsrf(delete(BASE + "/movimientos/" + automatico + "?version=0"))))
                .isEqualTo("movimiento_automatico");
        String vista = cuerpo(tesorero.hacer(get(BASE + "/movimientos/" + automatico)));
        assertThat((Boolean) JsonPath.read(vista, "$.editable")).isFalse();
        assertThat((String) JsonPath.read(vista, "$.reciboId")).isEqualTo(recibo);

        // Idempotencia: un segundo apunte del mismo cobro no entra.
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO movimiento (id, entidad_id, ejercicio, fecha, tipo, cuenta_id, categoria_id, importe, concepto,
                       origen, cobro_id, creado_por)
                SELECT gen_random_uuid(), entidad_id, ejercicio, fecha, tipo, cuenta_id, categoria_id, importe, concepto,
                       origen, cobro_id, creado_por FROM movimiento WHERE id = ?""", UUID.fromString(automatico)))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void unaRemesaCargadaEsUnApuntePorCategoriaYLaDevolucionLoRectifica() throws Exception {
        jdbc.update("UPDATE entidad SET acreedor_sepa_id = ?, iban_cifrado = ? WHERE id = ?", "ES23000G12345678",
                cifrador.cifrar(IBAN_ENTIDAD), entidadA);
        String padre = crearHermano("Padre", IBAN_PADRE, null);
        String hija = crearHermano("Hija", null, padre);
        MvcResult m = tesorero.hacerConCsrf(json(post(HERMANOS + "/" + padre + "/mandatos"),
                "{\"referencia\": \"PADRE-1\", \"fechaFirma\": \"2024-01-10\"}"));
        assertThat(estado(m)).as(cuerpo(m)).isEqualTo(201);
        emitir("Cena", "20.00", padre, hija);
        emitir("Lotería", "5.50", padre);
        String fechaCobro = CalendarioTarget.sumarHabiles(HOY, 3).toString();
        MvcResult remesa = tesorero.hacerConCsrf(json(post(BASE + "/remesas"), """
                {"fechaCobro": "%s", "formaEnvio": "MANUAL", "totalEsperado": 45.50, "pagadoresExcluidos": []}"""
                .formatted(fechaCobro)));
        assertThat(estado(remesa)).as(cuerpo(remesa)).isIn(200, 201);
        String id = JsonPath.read(cuerpo(remesa), "$.id");
        jdbc.update("UPDATE remesa SET fecha_cobro = ? WHERE id = ?", HOY.minusDays(1), UUID.fromString(id));
        MvcResult carga = tesorero.hacerConCsrf(post(BASE + "/remesas/" + id + "/carga"));
        assertThat(estado(carga)).as(cuerpo(carga)).isEqualTo(200);

        List<String> apuntes = jdbc.queryForList("""
                SELECT c.nombre || ':' || cat.nombre || ':' || m.importe || ':' || m.fecha FROM movimiento m
                  JOIN cuenta_tesoreria c ON c.id = m.cuenta_id JOIN categoria_movimiento cat ON cat.id = m.categoria_id
                 WHERE m.entidad_id = ? AND m.origen = 'REMESA'""", String.class, entidadA);
        assertThat(apuntes).containsExactly("Banco:Cuotas extraordinarias:45.50:" + HOY.minusDays(1));

        String adeudo = jdbc.queryForObject("SELECT id::text FROM remesa_adeudo WHERE remesa_id = ?", String.class,
                UUID.fromString(id));
        MvcResult devolucion = tesorero.hacerConCsrf(json(post(BASE + "/remesas/" + id + "/adeudos/" + adeudo + "/devolucion"),
                "{\"motivo\": \"AM04\"}"));
        assertThat(estado(devolucion)).as(cuerpo(devolucion)).isEqualTo(200);
        assertThat(jdbc.queryForObject("""
                SELECT SUM(importe) FROM movimiento WHERE entidad_id = ? AND origen = 'RECTIFICACION'""",
                BigDecimal.class, entidadA)).isEqualByComparingTo("-45.50");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movimiento WHERE entidad_id = ? AND origen = 'RECTIFICACION'",
                Long.class, entidadA)).isEqualTo(3);
        String ejercicio = cuerpo(tesorero.hacer(get(BASE + "/ejercicios/" + EJERCICIO)));
        assertThat(importe(ejercicio, "$.saldos[?(@.nombre == 'Banco')].saldoFinal")).isEqualByComparingTo("0.00");
    }

    // --- Cierre -----------------------------------------------------------------------------------

    @Test
    void unEjercicioCerradoRechazaCualquierCambio() throws Exception {
        String caja = cuenta("Caja");
        cambiarApertura(caja, "10.00", ANTERIOR);
        String antiguo = crearMovimiento("INGRESO", ANTERIOR + "-06-15", caja, null, categoria("Donativos"), "100.00",
                "Donativo de junio");
        String recibo = reciboDe("Dos", "30.00");
        cobrar(recibo, "{\"fecha\": \"" + ANTERIOR + "-12-30\", \"medio\": \"EFECTIVO\"}");
        String cobro = jdbc.queryForObject("SELECT id::text FROM cobro WHERE recibo_id = ?", String.class,
                UUID.fromString(recibo));

        assertThat(error(cerrar(EJERCICIO, "CERRAR " + EJERCICIO))).isEqualTo("ejercicio_no_terminado");
        assertThat(error(cerrar(ANTERIOR, "cerrar"))).isEqualTo("confirmacion_incorrecta");
        String lista = cuerpo(tesorero.hacer(get(BASE + "/ejercicios")));
        assertThat(JsonPath.<List<Boolean>>read(lista, "$[?(@.ejercicio == " + ANTERIOR + ")].cerrable")).containsExactly(true);
        MvcResult cierre = cerrar(ANTERIOR, "cerrar " + ANTERIOR);
        assertThat(estado(cierre)).as(cuerpo(cierre)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(cierre), "$.estado")).isEqualTo("CERRADO");
        assertThat(importe(cuerpo(cierre), "$.ingresos")).isEqualByComparingTo("130.00");
        assertThat(importe(cuerpo(cierre), "$.saldos[?(@.nombre == 'Caja')].saldoFinal")).isEqualByComparingTo("140.00");
        assertThat(error(cerrar(ANTERIOR, "CERRAR " + ANTERIOR))).isEqualTo("ejercicio_cerrado");

        // Nada con fecha en el ejercicio cerrado.
        assertThat(error(movimiento("GASTO", ANTERIOR + "-07-01", caja, null, categoria("Suministros"), "1.00", "Tarde")))
                .isEqualTo("ejercicio_cerrado");
        assertThat(error(tesorero.hacerConCsrf(json(put(BASE + "/movimientos/" + antiguo), cuerpoMovimiento("INGRESO",
                ANTERIOR + "-06-15", caja, null, categoria("Donativos"), "1.00", "Cambio", 0L))))).isEqualTo("ejercicio_cerrado");
        assertThat(error(tesorero.hacerConCsrf(json(put(BASE + "/movimientos/" + antiguo), cuerpoMovimiento("INGRESO",
                hoy(), caja, null, categoria("Donativos"), "100.00", "Mover al abierto", 0L))))).isEqualTo("ejercicio_cerrado");
        assertThat(error(tesorero.hacerConCsrf(delete(BASE + "/movimientos/" + antiguo + "?version=0"))))
                .isEqualTo("ejercicio_cerrado");
        assertThat(error(cambiarApertura(caja, "99.00", ANTERIOR))).isEqualTo("ejercicio_cerrado");
        String otro = reciboDe("Tres", "10.00");
        MvcResult cobroTarde = cobrar(otro, "{\"fecha\": \"" + ANTERIOR + "-12-31\", \"medio\": \"EFECTIVO\"}");
        assertThat(error(cobroTarde)).isEqualTo("ejercicio_cerrado");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cobro WHERE recibo_id = ?", Long.class, UUID.fromString(otro)))
                .isZero();

        // Anular un cobro del ejercicio cerrado se apunta hoy, en el abierto.
        MvcResult anular = tesorero.hacerConCsrf(json(post(BASE + "/cobros/" + cobro + "/anulacion"), "{\"motivo\": \"Error\"}"));
        assertThat(estado(anular)).as(cuerpo(anular)).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT ejercicio || ':' || importe FROM movimiento WHERE entidad_id = ? AND origen = 'RECTIFICACION'",
                String.class, entidadA)).isEqualTo(EJERCICIO + ":-30.00");

        // Los saldos de cierre pasan al siguiente.
        String actual = cuerpo(tesorero.hacer(get(BASE + "/ejercicios/" + EJERCICIO)));
        assertThat(importe(actual, "$.saldos[?(@.nombre == 'Caja')].inicial")).isEqualByComparingTo("140.00");
        assertThat(importe(actual, "$.saldos[?(@.nombre == 'Caja')].saldoFinal")).isEqualByComparingTo("110.00");
        assertThat(importe(cuerpo(tesorero.hacer(get(BASE + "/ejercicios/" + ANTERIOR))), "$.ingresos"))
                .isEqualByComparingTo("130.00");

        // Y la base de datos lo impide por su cuenta.
        assertThatThrownBy(() -> jdbc.update("UPDATE movimiento SET importe = 1 WHERE id = ?", UUID.fromString(antiguo)))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM movimiento WHERE id = ?", UUID.fromString(antiguo)))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE ejercicio_contable SET estado = 'ABIERTO', cerrado = NULL "
                + "WHERE entidad_id = ? AND ejercicio = ?", entidadA, ANTERIOR)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE saldo_ejercicio SET saldo_final = 0 WHERE entidad_id = ?", entidadA))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE cuenta_tesoreria SET saldo_apertura = 0 WHERE id = ?",
                UUID.fromString(caja))).isInstanceOf(DataAccessException.class);
        assertThat(jdbc.queryForObject("SELECT importe FROM movimiento WHERE id = ?", BigDecimal.class,
                UUID.fromString(antiguo))).isEqualByComparingTo("100.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion = 'ejercicio.cerrar'",
                Long.class, entidadA)).isEqualTo(1);
    }

    @Test
    void losEjerciciosSeCierranEnOrden() throws Exception {
        String caja = cuenta("Caja");
        cambiarApertura(caja, "0.00", EJERCICIO - 2);
        crearMovimiento("INGRESO", (EJERCICIO - 2) + "-03-01", caja, null, categoria("Donativos"), "5.00", "Uno");
        crearMovimiento("INGRESO", ANTERIOR + "-03-01", caja, null, categoria("Donativos"), "7.00", "Dos");
        assertThat(error(cerrar(ANTERIOR, "CERRAR " + ANTERIOR))).isEqualTo("ejercicio_anterior_abierto");
        assertThat(estado(cerrar(EJERCICIO - 2, "CERRAR " + (EJERCICIO - 2)))).isEqualTo(200);
        String anterior = cuerpo(cerrar(ANTERIOR, "CERRAR " + ANTERIOR));
        assertThat(importe(anterior, "$.saldos[?(@.nombre == 'Caja')].inicial")).isEqualByComparingTo("5.00");
        assertThat(importe(anterior, "$.saldos[?(@.nombre == 'Caja')].saldoFinal")).isEqualByComparingTo("12.00");
        // Un ejercicio anterior a uno cerrado tampoco admite nada.
        assertThat(error(cambiarApertura(caja, "0.00", EJERCICIO - 3))).isEqualTo("ejercicio_cerrado");
        MvcResult nueva = tesorero.hacerConCsrf(json(post(BASE + "/cuentas"),
                "{\"tipo\": \"CAJA\", \"nombre\": \"Caja vieja\", \"ejercicioApertura\": " + (EJERCICIO - 3) + "}"));
        assertThat(error(nueva)).isEqualTo("ejercicio_cerrado");
    }

    // --- Estabilización E7 ------------------------------------------------------------------------

    @Test
    void unCobroAnteriorALaAperturaDeLaCuentaEntraEnLosSaldosYEnElCierre() throws Exception {
        // Caja y Banco nacen este ejercicio; un cobro en efectivo del 30 de diciembre anterior (típico en enero).
        assertThat(cuenta("Caja")).isNotNull();
        String recibo = reciboDe("Enero", "30.00");
        MvcResult cobro = cobrar(recibo, "{\"fecha\": \"" + ANTERIOR + "-12-30\", \"medio\": \"EFECTIVO\"}");
        assertThat(estado(cobro)).as(cuerpo(cobro)).isIn(200, 201);
        assertThat(jdbc.queryForObject("SELECT ejercicio_apertura FROM cuenta_tesoreria WHERE entidad_id = ? AND tipo = 'CAJA'",
                Integer.class, entidadA)).isEqualTo(ANTERIOR);

        String anterior = cuerpo(tesorero.hacer(get(BASE + "/ejercicios/" + ANTERIOR)));
        assertThat(importe(anterior, "$.ingresos")).isEqualByComparingTo("30.00");
        assertThat(importe(anterior, "$.saldos[?(@.nombre == 'Caja')].saldoFinal")).isEqualByComparingTo("30.00");
        MvcResult cierre = cerrar(ANTERIOR, "CERRAR " + ANTERIOR);
        assertThat(estado(cierre)).as(cuerpo(cierre)).isEqualTo(200);
        assertThat(importe(cuerpo(cierre), "$.saldos[?(@.nombre == 'Caja')].saldoFinal")).isEqualByComparingTo("30.00");
        // El informe de estado y el ejercicio siguiente parten de ese saldo: libro, cierre e informes cuadran.
        String actual = cuerpo(tesorero.hacer(get(BASE + "/ejercicios/" + EJERCICIO)));
        assertThat(importe(actual, "$.saldos[?(@.nombre == 'Caja')].inicial")).isEqualByComparingTo("30.00");
        String estadoAnterior = cuerpo(tesorero.hacer(get(BASE + "/informes/estado?ejercicio=" + ANTERIOR)));
        assertThat(importe(estadoAnterior, "$.cuentas[?(@.nombre == 'Caja')].saldoFinal")).isEqualByComparingTo("30.00");
    }

    @Test
    void unaRemesaYSuDevolucionConElEjercicioYaCerradoSeApuntanHoy() throws Exception {
        jdbc.update("UPDATE entidad SET acreedor_sepa_id = ?, iban_cifrado = ? WHERE id = ?", "ES23000G12345678",
                cifrador.cifrar(IBAN_ENTIDAD), entidadA);
        String padre = crearHermano("Padre", IBAN_PADRE, null);
        MvcResult m = tesorero.hacerConCsrf(json(post(HERMANOS + "/" + padre + "/mandatos"),
                "{\"referencia\": \"PADRE-1\", \"fechaFirma\": \"2024-01-10\"}"));
        assertThat(estado(m)).as(cuerpo(m)).isEqualTo(201);
        emitir("Cena", "20.00", padre);
        MvcResult remesa = tesorero.hacerConCsrf(json(post(BASE + "/remesas"), """
                {"fechaCobro": "%s", "formaEnvio": "MANUAL", "totalEsperado": 20.00, "pagadoresExcluidos": []}"""
                .formatted(CalendarioTarget.sumarHabiles(HOY, 3))));
        assertThat(estado(remesa)).as(cuerpo(remesa)).isIn(200, 201);
        String id = JsonPath.read(cuerpo(remesa), "$.id");
        LocalDate diciembre = LocalDate.of(ANTERIOR, 12, 20);
        jdbc.update("UPDATE remesa SET fecha_cobro = ? WHERE id = ?", diciembre, UUID.fromString(id));
        // El ejercicio anterior ya está cerrado cuando se carga la remesa y cuando llega la devolución.
        String caja = cuenta("Caja");
        cambiarApertura(caja, "0.00", ANTERIOR);
        crearMovimiento("INGRESO", ANTERIOR + "-06-01", caja, null, categoria("Donativos"), "1.00", "Donativo");
        assertThat(estado(cerrar(ANTERIOR, "CERRAR " + ANTERIOR))).isEqualTo(200);

        MvcResult carga = tesorero.hacerConCsrf(post(BASE + "/remesas/" + id + "/carga"));
        assertThat(estado(carga)).as(cuerpo(carga)).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT fecha || ':' || ejercicio || ':' || importe FROM movimiento"
                + " WHERE entidad_id = ? AND origen = 'REMESA'", String.class, entidadA))
                .isEqualTo(HOY + ":" + EJERCICIO + ":20.00");
        assertThat(jdbc.queryForObject("SELECT concepto FROM movimiento WHERE entidad_id = ? AND origen = 'REMESA'",
                String.class, entidadA)).startsWith("Del 20/12/" + ANTERIOR);

        String adeudo = jdbc.queryForObject("SELECT id::text FROM remesa_adeudo WHERE remesa_id = ?", String.class,
                UUID.fromString(id));
        MvcResult devolucion = tesorero.hacerConCsrf(json(post(BASE + "/remesas/" + id + "/adeudos/" + adeudo + "/devolucion"),
                "{\"motivo\": \"AM04\"}"));
        assertThat(estado(devolucion)).as(cuerpo(devolucion)).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT fecha || ':' || ejercicio || ':' || importe FROM movimiento"
                + " WHERE entidad_id = ? AND origen = 'RECTIFICACION'", String.class, entidadA))
                .isEqualTo(HOY + ":" + EJERCICIO + ":-20.00");
        String actual = cuerpo(tesorero.hacer(get(BASE + "/ejercicios/" + EJERCICIO)));
        assertThat(importe(actual, "$.saldos[?(@.nombre == 'Banco')].saldoFinal")).isEqualByComparingTo("0.00");
    }

    @Test
    void elInicioDelEjercicioNoCambiaUnaVezUsado() throws Exception {
        Navegador admin = personaCon(entidadA, "CONFIGURACION:EDITAR", "TESORERIA:EDITAR");
        String cuerpo = """
                {"localidad": "Puente Genil", "codigoPostal": "14500", "emailRespuesta": "secretaria@ejemplo.org",
                 "colorPrimario": "#1d3b6b", "inicioEjercicioMes": %d, "inicioEjercicioDia": 1}""";
        // Sin usar todavía, se puede cambiar (y volver).
        MvcResult libre = admin.hacerConCsrf(json(put("/api/entidad/configuracion"), cuerpo.formatted(9)));
        assertThat(estado(libre)).as(cuerpo(libre)).isEqualTo(200);
        assertThat(estado(admin.hacerConCsrf(json(put("/api/entidad/configuracion"), cuerpo.formatted(1))))).isEqualTo(200);

        crearMovimiento("INGRESO", hoy(), cuenta("Caja"), null, categoria("Donativos"), "1.00", "Primer apunte");
        MvcResult usado = admin.hacerConCsrf(json(put("/api/entidad/configuracion"), cuerpo.formatted(9)));
        assertThat(estado(usado)).as(cuerpo(usado)).isEqualTo(422);
        assertThat(cuerpo(usado)).contains("inicioEjercicioDia");
        assertThat(jdbc.queryForObject("SELECT inicio_ejercicio_mes FROM entidad WHERE id = ?", Integer.class, entidadA))
                .isEqualTo(1);
    }

    // --- Permisos y entidades ---------------------------------------------------------------------

    @Test
    void conVerSeConsultaPeroNoSeEscribe() throws Exception {
        Navegador lector = personaCon(entidadA, "TESORERIA:VER");
        Navegador ajeno = personaCon(entidadA, "CENSO:EDITAR");
        assertThat(estado(lector.hacer(get(BASE + "/movimientos")))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(BASE + "/ejercicios")))).isEqualTo(200);
        String caja = JsonPath.read(cuerpo(lector.hacer(get(BASE + "/cuentas"))), "$[0].id");
        String cat = JsonPath.read(cuerpo(lector.hacer(get(BASE + "/categorias-movimiento"))), "$[0].id");
        assertThat(estado(lector.hacerConCsrf(json(post(BASE + "/movimientos"),
                cuerpoMovimiento("INGRESO", hoy(), caja, null, cat, "1.00", "x", null))))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(post(BASE + "/cuentas"), "{\"tipo\": \"CAJA\", \"nombre\": \"X\"}"))))
                .isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(post(BASE + "/ejercicios/" + ANTERIOR + "/cierre"),
                "{\"confirmacion\": \"CERRAR " + ANTERIOR + "\"}")))).isEqualTo(403);
        assertThat(estado(ajeno.hacer(get(BASE + "/movimientos")))).isEqualTo(403);
        assertThat(estado(ajeno.hacer(get(BASE + "/cuentas")))).isEqualTo(403);
        // Consultar no crea ejercicios (el de hoy se muestra vacío): nacen con el primer apunte.
        assertThat(estado(lector.hacer(get(BASE + "/informes/resultados")))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(BASE + "/ejercicios/" + EJERCICIO)))).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ejercicio_contable WHERE entidad_id = ?", Long.class,
                entidadA)).isZero();
    }

    @Test
    void ningunaEntidadVeNiTocaElLibroDeOtra() throws Exception {
        String caja = cuenta("Caja");
        String donativos = categoria("Donativos");
        String id = crearMovimiento("INGRESO", hoy(), caja, null, donativos, "25.00", "Donativo de A");
        String cuerpo = cuerpoMovimiento("INGRESO", hoy(), caja, null, donativos, "1.00", "Desde B", 0L);

        MvcResult ver = tesoreroB.hacer(get(BASE + "/movimientos/" + id));
        assertThat(estado(ver)).isEqualTo(404);
        assertThat(error(ver)).isEqualTo("no_encontrado");
        assertThat(error(tesoreroB.hacerConCsrf(json(put(BASE + "/movimientos/" + id), cuerpo)))).isEqualTo("no_encontrado");
        assertThat(error(tesoreroB.hacerConCsrf(delete(BASE + "/movimientos/" + id + "?version=0")))).isEqualTo("no_encontrado");
        // B no puede apuntar en una cuenta ni con una categoría de A.
        assertThat(error(tesoreroB.hacerConCsrf(json(post(BASE + "/movimientos"), cuerpoMovimiento("INGRESO", hoy(), caja,
                null, donativos, "1.00", "Cruzado", null))))).isEqualTo("cuenta_no_valida");
        String cajaB = JsonPath.read(cuerpo(tesoreroB.hacer(get(BASE + "/cuentas"))), "$[0].id");
        assertThat(error(tesoreroB.hacerConCsrf(json(post(BASE + "/movimientos"), cuerpoMovimiento("INGRESO", hoy(), cajaB,
                null, donativos, "1.00", "Cruzado", null))))).isEqualTo("categoria_no_valida");
        assertThat(error(tesoreroB.hacerConCsrf(json(post(BASE + "/movimientos"), cuerpoMovimiento("TRASPASO", hoy(), cajaB,
                caja, null, "1.00", "Cruzado", null))))).isEqualTo("cuenta_no_valida");
        assertThat(error(tesoreroB.hacerConCsrf(json(put(BASE + "/cuentas/" + caja),
                "{\"tipo\": \"CAJA\", \"nombre\": \"Mía\", \"version\": 0}")))).isEqualTo("no_encontrado");
        assertThat(error(tesoreroB.hacerConCsrf(json(post(BASE + "/cuentas/" + caja + "/archivo"), "{\"archivada\": true}"))))
                .isEqualTo("no_encontrado");
        assertThat(error(tesoreroB.hacerConCsrf(json(put(BASE + "/categorias-movimiento/" + donativos),
                "{\"nombre\": \"Mía\", \"version\": 0}")))).isEqualTo("no_encontrado");

        String libroB = cuerpo(tesoreroB.hacer(get(BASE + "/movimientos")));
        assertThat(libroB).doesNotContain(id).doesNotContain("Donativo de A");
        String cuentasB = cuerpo(tesoreroB.hacer(get(BASE + "/cuentas")));
        assertThat(cuentasB).doesNotContain(caja);
        assertThat(importe(cuerpo(tesoreroB.hacer(get(BASE + "/ejercicios/" + EJERCICIO))), "$.ingresos"))
                .isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT importe FROM movimiento WHERE id = ?", BigDecimal.class, UUID.fromString(id)))
                .isEqualByComparingTo("25.00");
    }

    // --- Utilidades -------------------------------------------------------------------------------

    private static String hoy() {
        return HOY.toString();
    }

    private String cuenta(String nombre) throws Exception {
        String lista = cuerpo(tesorero.hacer(get(BASE + "/cuentas")));
        return JsonPath.<List<String>>read(lista, "$[?(@.nombre == '" + nombre + "')].id").get(0);
    }

    private String categoria(String nombre) throws Exception {
        String lista = cuerpo(tesorero.hacer(get(BASE + "/categorias-movimiento")));
        return JsonPath.<List<String>>read(lista, "$[?(@.nombre == '" + nombre + "')].id").get(0);
    }

    private MvcResult cambiarApertura(String cuenta, String saldo, Integer ejercicio) throws Exception {
        String lista = cuerpo(tesorero.hacer(get(BASE + "/cuentas")));
        String tipo = JsonPath.<List<String>>read(lista, "$[?(@.id == '" + cuenta + "')].tipo").get(0);
        String nombre = JsonPath.<List<String>>read(lista, "$[?(@.id == '" + cuenta + "')].nombre").get(0);
        String uso = JsonPath.<List<String>>read(lista, "$[?(@.id == '" + cuenta + "')].uso").get(0);
        Number version = JsonPath.<List<Number>>read(lista, "$[?(@.id == '" + cuenta + "')].version").get(0);
        MvcResult r = tesorero.hacerConCsrf(json(put(BASE + "/cuentas/" + cuenta), """
                {"tipo": "%s", "nombre": "%s", "uso": %s, "saldoApertura": %s, "ejercicioApertura": %s, "version": %d}"""
                .formatted(tipo, nombre, uso == null ? "null" : "\"" + uso + "\"", saldo,
                        ejercicio == null ? "null" : ejercicio, version.longValue())));
        if (!saldo.equals("99.00") && !(ejercicio != null && ejercicio == EJERCICIO - 3)) {
            assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        }
        return r;
    }

    private MvcResult archivar(String ruta, boolean archivada) throws Exception {
        return tesorero.hacerConCsrf(json(post(ruta + "/archivo"), "{\"archivada\": " + archivada + "}"));
    }

    private static String cuerpoMovimiento(String tipo, String fecha, String cuenta, String destino, String categoria,
            String importe, String concepto, Long version) {
        return """
                {"tipo": "%s", "fecha": "%s", "cuentaId": "%s", "cuentaDestinoId": %s, "categoriaId": %s,
                 "importe": %s, "concepto": "%s", "version": %s}""".formatted(tipo, fecha, cuenta,
                destino == null ? "null" : "\"" + destino + "\"", categoria == null ? "null" : "\"" + categoria + "\"",
                importe, concepto, version == null ? "null" : version);
    }

    private MvcResult movimiento(String tipo, String fecha, String cuenta, String destino, String categoria,
            String importe, String concepto) throws Exception {
        return tesorero.hacerConCsrf(json(post(BASE + "/movimientos"),
                cuerpoMovimiento(tipo, fecha, cuenta, destino, categoria, importe, concepto, null)));
    }

    private String crearMovimiento(String tipo, String fecha, String cuenta, String destino, String categoria,
            String importe, String concepto) throws Exception {
        MvcResult r = movimiento(tipo, fecha, cuenta, destino, categoria, importe, concepto);
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private MvcResult cerrar(int ejercicio, String confirmacion) throws Exception {
        return tesorero.hacerConCsrf(json(post(BASE + "/ejercicios/" + ejercicio + "/cierre"),
                "{\"confirmacion\": \"" + confirmacion + "\"}"));
    }

    /** Un hermano con un recibo extraordinario de un plazo; devuelve el id del recibo. */
    private String reciboDe(String nombre, String importe) throws Exception {
        String h = crearHermano(nombre, null, null);
        emitir(nombre, importe, h);
        return jdbc.queryForObject("SELECT id::text FROM recibo WHERE hermano_id = ? ORDER BY numero LIMIT 1", String.class,
                UUID.fromString(h));
    }

    private void emitir(String concepto, String importe, String... hermanos) throws Exception {
        String lista = String.join("\", \"", hermanos);
        MvcResult r = tesorero.hacerConCsrf(json(post(BASE + "/extraordinarias"), """
                {"concepto": "%s", "importe": %s, "fechaCargo": "%s", "plazos": 1, "alcance": "HERMANOS",
                 "hermanos": ["%s"]}""".formatted(concepto, importe, EJERCICIO + "-01-15", lista)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        String cuota = JsonPath.read(cuerpo(r), "$.cuota.id");
        MvcResult e = tesorero.hacerConCsrf(post(BASE + "/extraordinarias/" + cuota + "/emision"));
        assertThat(estado(e)).as(cuerpo(e)).isEqualTo(200);
    }

    private MvcResult cobrar(String recibo, String cuerpo) throws Exception {
        String version = jdbc.queryForObject("SELECT version::text FROM recibo WHERE id = ?", String.class,
                UUID.fromString(recibo));
        return tesorero.hacerConCsrf(json(post(BASE + "/recibos/" + recibo + "/cobros"),
                cuerpo.replaceFirst("\\}$", ", \"version\": " + version + "}")));
    }

    private String crearHermano(String nombre, String iban, String pagador) throws Exception {
        String extra = (iban == null ? "" : ", \"iban\": \"" + iban + "\"")
                + (pagador == null ? "" : ", \"pagadorId\": \"" + pagador + "\"");
        MvcResult r = tesorero.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "fechaAlta": "2020-01-10"%s}""".formatted(nombre, extra)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private static BigDecimal importe(String json, String ruta) {
        Object valor = JsonPath.read(json, ruta);
        if (valor instanceof List<?> lista) {
            valor = lista.get(0);
        }
        return new BigDecimal(valor.toString());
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

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder p, String cuerpo) {
        return p.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    private static int estado(MvcResult r) {
        return r.getResponse().getStatus();
    }

    private static String cuerpo(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString();
    }

    private static String error(MvcResult r) throws Exception {
        return JsonPath.read(cuerpo(r), "$.error");
    }
}

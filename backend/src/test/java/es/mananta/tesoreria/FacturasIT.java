package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;
import es.mananta.comun.ficheros.MuestrasFicheros;

/** Proveedores y facturas recibidas: registro, fichero, pago con un único gasto, vencimientos y avisos (S34). */
class FacturasIT extends PruebaAccesoCruzado {

    private static final String BASE = "/api/tesoreria";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final LocalDate HOY = LocalDate.now(MADRID);
    private static final int EJERCICIO = HOY.getYear();
    private static final int ANTERIOR = EJERCICIO - 1;
    private static final String NIF = "B12345674";
    private static final String IBAN = "ES7921000813610123456789";

    @Autowired
    private AvisoVencimientosFacturas avisos;

    private Navegador tesorero;
    private Navegador tesoreroB;
    private String emailTesorero;

    @BeforeEach
    void tesoreros() throws Exception {
        AUTH.olvidarFallos();
        Persona persona = Persona.nueva("Tesorera A", "hermano");
        emailTesorero = persona.email();
        tesorero = personaCon(entidadA, persona, "TESORERIA:EDITAR");
        tesoreroB = personaCon(entidadB, Persona.nueva("Tesorero B", "hermano"), "TESORERIA:EDITAR");
    }

    // --- Proveedores ------------------------------------------------------------------------------

    @Test
    void unProveedorGuardaCifradosSusDatosYSuNifNoSeRepite() throws Exception {
        MvcResult alta = tesorero.hacerConCsrf(json(post(BASE + "/proveedores"), """
                {"nombre": "Floristería La Rosa", "nif": "b-12345674", "correo": "Rosa@Ejemplo.org",
                 "telefono": "600 111 222", "iban": "%s", "categoriaId": "%s"}""".formatted(IBAN, categoria("Flores y cera"))));
        assertThat(estado(alta)).as(cuerpo(alta)).isEqualTo(201);
        String id = JsonPath.read(cuerpo(alta), "$.id");
        assertThat((String) JsonPath.read(cuerpo(alta), "$.nif")).isEqualTo(NIF);
        assertThat((String) JsonPath.read(cuerpo(alta), "$.correo")).isEqualTo("rosa@ejemplo.org");
        assertThat((String) JsonPath.read(cuerpo(alta), "$.ibanEnmascarado")).isEqualTo("**** 6789");
        assertThat(cuerpo(alta)).doesNotContain(IBAN);
        String fila = jdbc.queryForObject("SELECT nif_cifrado || telefono_cifrado || iban_cifrado FROM proveedor WHERE id = ?",
                String.class, UUID.fromString(id));
        assertThat(fila).doesNotContain(NIF).doesNotContain("600").doesNotContain("6789");

        MvcResult repetido = tesorero.hacerConCsrf(json(post(BASE + "/proveedores"),
                "{\"nombre\": \"Otra\", \"nif\": \"" + NIF + "\"}"));
        assertThat(error(repetido)).isEqualTo("nif_repetido");
        assertThat(estado(tesorero.hacerConCsrf(json(post(BASE + "/proveedores"),
                "{\"nombre\": \"Mal NIF\", \"nif\": \"B12345670\"}")))).isEqualTo(422);
        assertThat(error(tesorero.hacerConCsrf(json(post(BASE + "/proveedores"),
                "{\"nombre\": \"Categoría de ingreso\", \"categoriaId\": \"" + categoria("Donativos") + "\"}"))))
                .isEqualTo("categoria_no_valida");
        // En otra entidad el mismo NIF sí vale.
        assertThat(estado(tesoreroB.hacerConCsrf(json(post(BASE + "/proveedores"),
                "{\"nombre\": \"La Rosa\", \"nif\": \"" + NIF + "\"}")))).isEqualTo(201);

        // Cambiar sin IBAN lo conserva; con la versión vieja, conflicto.
        MvcResult cambio = tesorero.hacerConCsrf(json(put(BASE + "/proveedores/" + id),
                "{\"nombre\": \"Floristería La Rosa SL\", \"nif\": \"" + NIF + "\", \"version\": 0}"));
        assertThat(estado(cambio)).as(cuerpo(cambio)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(cambio), "$.ibanEnmascarado")).isEqualTo("**** 6789");
        assertThat(error(tesorero.hacerConCsrf(json(put(BASE + "/proveedores/" + id),
                "{\"nombre\": \"Otra vez\", \"version\": 0}")))).isEqualTo("conflicto");

        // Archivado: no admite facturas nuevas y sale de la lista por defecto.
        assertThat(estado(tesorero.hacerConCsrf(json(post(BASE + "/proveedores/" + id + "/archivo"),
                "{\"archivada\": true}")))).isEqualTo(200);
        assertThat(cuerpo(tesorero.hacer(get(BASE + "/proveedores")))).doesNotContain(id);
        assertThat(cuerpo(tesorero.hacer(get(BASE + "/proveedores?archivados=true")))).contains(id);
        assertThat(error(crearFactura(id, "F-1", hoy(), null, "100.00", null, null))).isEqualTo("proveedor_no_valido");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion LIKE 'proveedor.%'",
                Long.class, entidadA)).isEqualTo(3);
    }

    // --- Facturas ---------------------------------------------------------------------------------

    @Test
    void unaFacturaSeRegistraConSuFicheroYSeValida() throws Exception {
        String proveedor = proveedor("Cerería San José", "Flores y cera");
        MvcResult alta = crearFactura(proveedor, "2026/015", hoy(), null, "120.50", null, MuestrasFicheros.pdf());
        assertThat(estado(alta)).as(cuerpo(alta)).isEqualTo(201);
        String factura = cuerpo(alta);
        String id = JsonPath.read(factura, "$.factura.id");
        assertThat((String) JsonPath.read(factura, "$.factura.categoria")).isEqualTo("Flores y cera");
        assertThat((String) JsonPath.read(factura, "$.factura.fechaVencimiento")).isEqualTo(hoy());
        assertThat((String) JsonPath.read(factura, "$.factura.estado")).isEqualTo("PENDIENTE");
        assertThat((Boolean) JsonPath.read(factura, "$.factura.conFichero")).isTrue();
        assertThat((String) JsonPath.read(factura, "$.ficheroTipo")).isEqualTo("application/pdf");

        MvcResult descarga = tesorero.hacer(get(BASE + "/facturas/" + id + "/fichero"));
        assertThat(estado(descarga)).isEqualTo(200);
        assertThat(descarga.getResponse().getContentAsByteArray()).isEqualTo(MuestrasFicheros.pdf());
        assertThat(descarga.getResponse().getHeader("Content-Disposition")).startsWith("attachment");

        // Mismo número del mismo proveedor (sin distinguir mayúsculas): repetida; de otro proveedor, vale.
        assertThat(error(crearFactura(proveedor, "2026/015", hoy(), null, "1.00", null, null))).isEqualTo("factura_repetida");
        String otro = proveedor("Electricidad del Sur", "Suministros");
        assertThat(estado(crearFactura(otro, "2026/015", hoy(), null, "1.00", null, null))).isEqualTo(201);

        assertThat(estado(crearFactura(proveedor, "V-1", hoy(), HOY.minusDays(1).toString(), "1.00", null, null)))
                .isEqualTo(422);
        assertThat(estado(crearFactura(proveedor, "V-2", HOY.plusDays(1).toString(), null, "1.00", null, null)))
                .isEqualTo(422);
        assertThat(estado(crearFactura(proveedor, "V-3", hoy(), null, "0.00", null, null))).isEqualTo(422);
        assertThat(estado(crearFactura(proveedor, "V-4", hoy(), null, "1.005", null, null))).isEqualTo(422);
        assertThat(error(crearFactura(proveedor, "V-5", hoy(), null, "1.00", categoria("Donativos"), null)))
                .isEqualTo("categoria_no_valida");
        String sinCategoria = proveedor("Sin categoría", null);
        assertThat(estado(crearFactura(sinCategoria, "V-6", hoy(), null, "1.00", null, null))).isEqualTo(422);
        MvcResult disfrazado = crearFactura(proveedor, "V-7", hoy(), null, "1.00", null, MuestrasFicheros.ejecutable());
        assertThat(error(disfrazado)).isEqualTo("tipo_fichero_no_permitido");
        MvcResult grande = crearFactura(proveedor, "V-8", hoy(), null, "1.00", null, new byte[10 * 1024 * 1024 + 1]);
        assertThat(estado(grande)).isEqualTo(413);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM factura_recibida WHERE entidad_id = ? AND numero LIKE 'V-%'",
                Long.class, entidadA)).isZero();

        // Sustituir el fichero borra el anterior.
        String antes = jdbc.queryForObject("SELECT fichero_id::text FROM factura_recibida WHERE id = ?", String.class,
                UUID.fromString(id));
        MvcResult sustituir = tesorero.hacerConCsrf(ficheroNuevo(id, "factura.png", MuestrasFicheros.png()));
        assertThat(estado(sustituir)).as(cuerpo(sustituir)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(sustituir), "$.ficheroTipo")).isEqualTo("image/png");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fichero WHERE id = ?", Long.class, UUID.fromString(antes)))
                .isZero();
    }

    @Test
    void pagarDejaExactamenteUnGastoYDeshacerLoCompensaSinTocarlo() throws Exception {
        String caja = cuenta("Caja");
        String proveedor = proveedor("Seguros Óptimo", "Seguros");
        String id = idFactura(crearFactura(proveedor, "S-1", hoy(), null, "300.00", null, null));

        MvcResult pago = pagar(id, "{\"cuentaId\": \"" + caja + "\", \"nota\": \"En mano\"}");
        assertThat(estado(pago)).as(cuerpo(pago)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(pago), "$.factura.estado")).isEqualTo("PAGADA");
        String movimiento = JsonPath.read(cuerpo(pago), "$.pagos[0].movimientoId");
        String gasto = cuerpo(tesorero.hacer(get(BASE + "/movimientos/" + movimiento)));
        assertThat((String) JsonPath.read(gasto, "$.origen")).isEqualTo("FACTURA");
        assertThat((String) JsonPath.read(gasto, "$.tipo")).isEqualTo("GASTO");
        assertThat((String) JsonPath.read(gasto, "$.categoria")).isEqualTo("Seguros");
        assertThat((String) JsonPath.read(gasto, "$.cuenta")).isEqualTo("Caja");
        assertThat((String) JsonPath.read(gasto, "$.facturaId")).isEqualTo(id);
        assertThat((Boolean) JsonPath.read(gasto, "$.editable")).isFalse();
        assertThat(importe(gasto, "$.importe")).isEqualByComparingTo("300.00");
        assertThat(contarMovimientos()).isEqualTo(1);

        // Pagar otra vez, editar o borrar el gasto: no.
        assertThat(error(pagar(id, "{}"))).isEqualTo("factura_no_pendiente");
        assertThat(error(tesorero.hacerConCsrf(delete(BASE + "/movimientos/" + movimiento + "?version=0"))))
                .isEqualTo("movimiento_automatico");
        assertThat(contarMovimientos()).isEqualTo(1);

        // Deshacer: rectificación negativa con fecha de hoy y la factura vuelve a pendiente.
        MvcResult deshacer = tesorero.hacerConCsrf(json(post(BASE + "/facturas/" + id + "/pago/deshacer"),
                "{\"motivo\": \"Se pagó por el banco\"}"));
        assertThat(estado(deshacer)).as(cuerpo(deshacer)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(deshacer), "$.factura.estado")).isEqualTo("PENDIENTE");
        assertThat((Boolean) JsonPath.read(cuerpo(deshacer), "$.pagos[0].vigente")).isFalse();
        assertThat(error(tesorero.hacerConCsrf(json(post(BASE + "/facturas/" + id + "/pago/deshacer"),
                "{\"motivo\": \"Otra vez\"}")))).isEqualTo("factura_no_pagada");
        assertThat(jdbc.queryForObject("SELECT importe FROM movimiento WHERE id = ?", BigDecimal.class,
                UUID.fromString(movimiento))).isEqualByComparingTo("300.00");

        // Pagar de nuevo, ahora por el banco (cuenta por defecto).
        MvcResult otraVez = pagar(id, "{}");
        assertThat(estado(otraVez)).as(cuerpo(otraVez)).isEqualTo(200);
        assertThat(jdbc.queryForList("""
                SELECT c.nombre || ':' || m.origen || ':' || m.importe FROM movimiento m
                  JOIN cuenta_tesoreria c ON c.id = m.cuenta_id WHERE m.entidad_id = ? ORDER BY m.creado, m.importe""",
                String.class, entidadA))
                .containsExactly("Caja:FACTURA:300.00", "Caja:RECTIFICACION:-300.00", "Banco:FACTURA:300.00");
        String ejercicio = cuerpo(tesorero.hacer(get(BASE + "/ejercicios/" + EJERCICIO)));
        assertThat(importe(ejercicio, "$.gastos")).isEqualByComparingTo("300.00");
        assertThat(importe(ejercicio, "$.saldos[?(@.nombre == 'Caja')].saldoFinal")).isEqualByComparingTo("0.00");
        assertThat(importe(ejercicio, "$.saldos[?(@.nombre == 'Banco')].saldoFinal")).isEqualByComparingTo("-300.00");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion IN ('factura.pagar', 'factura.deshacer_pago')""",
                Long.class, entidadA)).isEqualTo(3);
    }

    @Test
    void dosPagosSimultaneosDejanUnSoloPagoYUnSoloGasto() throws Exception {
        String id = idFactura(crearFactura(proveedor("Imprenta", "Material y oficina"), "I-1", hoy(), null, "45.00",
                null, null));
        ExecutorService hilos = Executors.newFixedThreadPool(3);
        int pagados = 0;
        try {
            Callable<MvcResult> tarea = () -> pagar(id, "{}");
            for (Future<MvcResult> f : hilos.invokeAll(List.of(tarea, tarea, tarea))) {
                int e = estado(f.get());
                assertThat(e).isIn(200, 409);
                pagados += e == 200 ? 1 : 0;
            }
        } finally {
            hilos.shutdown();
        }
        assertThat(pagados).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pago_factura WHERE factura_id = ?", Long.class,
                UUID.fromString(id))).isEqualTo(1);
        assertThat(contarMovimientos()).isEqualTo(1);
    }

    @Test
    void conElEjercicioCerradoNoSePagaEnElYDeshacerSeApuntaEnElAbierto() throws Exception {
        String caja = cuenta("Caja");
        cambiarApertura(caja, ANTERIOR);
        cambiarApertura(cuenta("Banco"), ANTERIOR);
        String proveedor = proveedor("Luz", "Suministros");
        String pagada = idFactura(crearFactura(proveedor, "L-1", ANTERIOR + "-11-30", null, "80.00", null, null));
        assertThat(estado(pagar(pagada, "{\"fecha\": \"" + ANTERIOR + "-12-01\", \"cuentaId\": \"" + caja + "\"}")))
                .isEqualTo(200);
        String pendiente = idFactura(crearFactura(proveedor, "L-2", ANTERIOR + "-12-15", null, "90.00", null, null));
        MvcResult cierre = tesorero.hacerConCsrf(json(post(BASE + "/ejercicios/" + ANTERIOR + "/cierre"),
                "{\"confirmacion\": \"CERRAR " + ANTERIOR + "\"}"));
        assertThat(estado(cierre)).as(cuerpo(cierre)).isEqualTo(200);

        assertThat(error(pagar(pendiente, "{\"fecha\": \"" + ANTERIOR + "-12-31\"}"))).isEqualTo("ejercicio_cerrado");
        assertThat(jdbc.queryForObject("SELECT estado FROM factura_recibida WHERE id = ?", String.class,
                UUID.fromString(pendiente))).isEqualTo("PENDIENTE");
        assertThat(estado(pagar(pendiente, "{}"))).isEqualTo(200);

        MvcResult deshacer = tesorero.hacerConCsrf(json(post(BASE + "/facturas/" + pagada + "/pago/deshacer"),
                "{\"motivo\": \"Error\"}"));
        assertThat(estado(deshacer)).as(cuerpo(deshacer)).isEqualTo(200);
        assertThat(jdbc.queryForObject("""
                SELECT ejercicio || ':' || importe || ':' || fecha FROM movimiento
                 WHERE entidad_id = ? AND origen = 'RECTIFICACION'""", String.class, entidadA))
                .isEqualTo(EJERCICIO + ":-80.00:" + hoy());
        assertThat(importe(cuerpo(tesorero.hacer(get(BASE + "/ejercicios/" + ANTERIOR))), "$.gastos"))
                .isEqualByComparingTo("80.00");
    }

    @Test
    void unaFacturaPagadaSoloCambiaLaNotaYUnaPendienteSeAnula() throws Exception {
        String proveedor = proveedor("Banda de música", "Cultos y actos");
        String id = idFactura(crearFactura(proveedor, "B-1", hoy(), null, "500.00", null, null));
        MvcResult cambio = tesorero.hacerConCsrf(json(put(BASE + "/facturas/" + id),
                cuerpoFactura(proveedor, "B-1", hoy(), HOY.plusDays(30).toString(), "550.00", null, "Procesión", 0L)));
        assertThat(estado(cambio)).as(cuerpo(cambio)).isEqualTo(200);
        assertThat(importe(cuerpo(cambio), "$.factura.importe")).isEqualByComparingTo("550.00");
        assertThat(estado(pagar(id, "{}"))).isEqualTo(200);

        assertThat(error(tesorero.hacerConCsrf(json(put(BASE + "/facturas/" + id),
                cuerpoFactura(proveedor, "B-1", hoy(), HOY.plusDays(30).toString(), "1.00", null, "Procesión", 2L)))))
                .isEqualTo("factura_no_pendiente");
        MvcResult nota = tesorero.hacerConCsrf(json(put(BASE + "/facturas/" + id),
                cuerpoFactura(proveedor, "B-1", hoy(), HOY.plusDays(30).toString(), "550.00", null, "Pagada en mano", 2L)));
        assertThat(estado(nota)).as(cuerpo(nota)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(nota), "$.nota")).isEqualTo("Pagada en mano");
        assertThat(error(tesorero.hacerConCsrf(json(post(BASE + "/facturas/" + id + "/anulacion"),
                "{\"motivo\": \"Duplicada\"}")))).isEqualTo("factura_no_pendiente");

        String otra = idFactura(crearFactura(proveedor, "B-2", hoy(), null, "20.00", null, null));
        MvcResult anulada = tesorero.hacerConCsrf(json(post(BASE + "/facturas/" + otra + "/anulacion"),
                "{\"motivo\": \"Duplicada\"}"));
        assertThat(estado(anulada)).as(cuerpo(anulada)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(anulada), "$.factura.estado")).isEqualTo("ANULADA");
        assertThat((String) JsonPath.read(cuerpo(anulada), "$.motivoAnulacion")).isEqualTo("Duplicada");
        assertThat(error(pagar(otra, "{}"))).isEqualTo("factura_no_pendiente");
        assertThat(error(tesorero.hacerConCsrf(ficheroNuevo(otra, "f.pdf", MuestrasFicheros.pdf()))))
                .isEqualTo("factura_anulada");
    }

    @Test
    void elJustificanteDeUnaFacturaPagadaNoSeSustituyeYDeshacerElPagoVuelveAAvisar() throws Exception {
        String proveedor = proveedor("Cerería San José", "Flores y cera");
        String id = idFactura(crearFactura(proveedor, "C-1", hoy(), null, "40.00", null, MuestrasFicheros.pdf()));
        // No se paga antes de la fecha de la factura.
        MvcResult antes = pagar(id, "{\"fecha\": \"" + HOY.minusDays(1) + "\"}");
        assertThat(estado(antes)).as(cuerpo(antes)).isEqualTo(422);
        assertThat(cuerpo(antes)).contains("fecha");
        assertThat(estado(pagar(id, "{}"))).isEqualTo(200);

        assertThat(error(tesorero.hacerConCsrf(ficheroNuevo(id, "otra.png", MuestrasFicheros.png()))))
                .isEqualTo("factura_pagada_con_fichero");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fichero f JOIN factura_recibida r ON r.fichero_id = f.id"
                + " WHERE r.id = ?", Long.class, UUID.fromString(id))).isEqualTo(1);

        jdbc.update("UPDATE factura_recibida SET aviso_plazo = now(), aviso_vencida = now() WHERE id = ?",
                UUID.fromString(id));
        MvcResult deshacer = tesorero.hacerConCsrf(json(post(BASE + "/facturas/" + id + "/pago/deshacer"),
                "{\"motivo\": \"Pago equivocado\"}"));
        assertThat(estado(deshacer)).as(cuerpo(deshacer)).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT aviso_plazo IS NULL AND aviso_vencida IS NULL FROM factura_recibida"
                + " WHERE id = ?", Boolean.class, UUID.fromString(id))).isTrue();
        // Pendiente otra vez: ya se puede sustituir, y la auditoría guarda la huella del anterior y del nuevo.
        MvcResult sustituir = tesorero.hacerConCsrf(ficheroNuevo(id, "otra.png", MuestrasFicheros.png()));
        assertThat(estado(sustituir)).as(cuerpo(sustituir)).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion = 'factura.fichero'"
                + " AND CAST(detalle AS text) LIKE '%sha256_anterior%'", Long.class, entidadA)).isEqualTo(1);
    }

    @Test
    void laListaFiltraPorVencimientoYElResumenCuentaVencidasYProximas() throws Exception {
        String proveedor = proveedor("Mantenimiento", "Mantenimiento de la sede");
        String emision = HOY.minusDays(40).toString();
        crearFactura(proveedor, "M-1", emision, HOY.minusDays(10).toString(), "10.00", null, null);
        crearFactura(proveedor, "M-2", emision, HOY.plusDays(3).toString(), "20.00", null, null);
        crearFactura(proveedor, "M-3", emision, HOY.plusDays(30).toString(), "30.00", null, null);
        String pagada = idFactura(crearFactura(proveedor, "M-4", emision, HOY.minusDays(5).toString(), "40.00", null, null));
        pagar(pagada, "{}");

        String todas = cuerpo(tesorero.hacer(get(BASE + "/facturas")));
        assertThat(JsonPath.<List<String>>read(todas, "$.elementos[*].numero")).containsExactly("M-1", "M-4", "M-2", "M-3");
        assertThat(importe(todas, "$.pendiente")).isEqualByComparingTo("60.00");
        assertThat(importe(todas, "$.vencido")).isEqualByComparingTo("10.00");
        assertThat(JsonPath.<List<Boolean>>read(todas, "$.elementos[?(@.numero == 'M-1')].vencida")).containsExactly(true);
        assertThat(JsonPath.<List<Boolean>>read(todas, "$.elementos[?(@.numero == 'M-2')].vencePronto")).containsExactly(true);
        assertThat(JsonPath.<List<Boolean>>read(todas, "$.elementos[?(@.numero == 'M-4')].vencida")).containsExactly(false);
        assertThat(numeros("?vencidas=true")).containsExactly("M-1");
        assertThat(numeros("?proximas=true")).containsExactly("M-2");
        assertThat(numeros("?vencidas=true&proximas=true")).containsExactly("M-1", "M-2");
        assertThat(numeros("?estado=PAGADA")).containsExactly("M-4");
        assertThat(numeros("?q=m-3")).containsExactly("M-3");

        String resumen = cuerpo(tesorero.hacer(get(BASE + "/facturas/resumen-vencimientos")));
        assertThat((Integer) JsonPath.read(resumen, "$.vencidas")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(resumen, "$.proximas")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(resumen, "$.dias")).isEqualTo(7);
        String lista = cuerpo(tesorero.hacer(get(BASE + "/proveedores")));
        assertThat(importe(lista, "$.elementos[0].importePendiente")).isEqualByComparingTo("60.00");
        assertThat((Integer) JsonPath.read(lista, "$.elementos[0].pendientes")).isEqualTo(3);
    }

    // --- Aviso de vencimientos --------------------------------------------------------------------

    @Test
    void elAvisoLlegaUnaVezAlEntrarEnPlazoYOtraAlVencerSoloAQuienPuedePagar() throws Exception {
        Persona lectora = Persona.nueva("Solo lectura", "hermano");
        personaCon(entidadA, lectora, "TESORERIA:VER");
        String proveedor = proveedor("Agua", "Suministros");
        String emision = HOY.minusDays(20).toString();
        String vencida = idFactura(crearFactura(proveedor, "A-1", emision, HOY.minusDays(1).toString(), "10.00", null, null));
        String proxima = idFactura(crearFactura(proveedor, "A-2", emision, HOY.plusDays(5).toString(), "20.00", null, null));
        crearFactura(proveedor, "A-3", emision, HOY.plusDays(20).toString(), "30.00", null, null);
        String pagada = idFactura(crearFactura(proveedor, "A-4", emision, HOY.minusDays(2).toString(), "40.00", null, null));
        pagar(pagada, "{}");

        avisos.avisarTodas();
        List<String> correos = correosDeAviso();
        assertThat(correos).containsExactly(emailTesorero);
        String texto = jdbc.queryForObject("""
                SELECT cuerpo_texto FROM correo_saliente WHERE entidad_id = ? AND asunto LIKE 'Facturas por pagar%'""",
                String.class, entidadA);
        assertThat(texto).contains("A-1").contains("A-2").doesNotContain("A-3").doesNotContain("A-4").contains("10,00 €");

        // Relanzar no repite.
        avisos.avisarTodas();
        assertThat(correosDeAviso()).hasSize(1);

        // La próxima, al vencer, se avisa otra vez.
        jdbc.update("UPDATE factura_recibida SET fecha_vencimiento = ? WHERE id = ?", HOY.minusDays(1), UUID.fromString(proxima));
        avisos.avisarTodas();
        assertThat(correosDeAviso()).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT aviso_vencida IS NOT NULL FROM factura_recibida WHERE id = ?", Boolean.class,
                UUID.fromString(vencida))).isTrue();

        // Con 0 días no sale correo.
        assertThat(estado(tesorero.hacerConCsrf(json(put(BASE + "/facturas/configuracion"), "{\"avisoDias\": 0}"))))
                .isEqualTo(200);
        crearFactura(proveedor, "A-5", emision, HOY.minusDays(1).toString(), "50.00", null, null);
        avisos.avisarTodas();
        assertThat(correosDeAviso()).hasSize(2);
        assertThat(estado(tesorero.hacerConCsrf(json(put(BASE + "/facturas/configuracion"), "{\"avisoDias\": 61}"))))
                .isEqualTo(422);
    }

    // --- Permisos y entidades ---------------------------------------------------------------------

    @Test
    void conVerSeConsultaPeroNoSeEscribe() throws Exception {
        String proveedor = proveedor("Gasóleo", "Suministros");
        String id = idFactura(crearFactura(proveedor, "G-1", hoy(), null, "10.00", null, MuestrasFicheros.pdf()));
        Navegador lector = personaCon(entidadA, Persona.nueva("Lector", "hermano"), "TESORERIA:VER");
        Navegador ajeno = personaCon(entidadA, Persona.nueva("Ajeno", "hermano"), "CENSO:EDITAR");
        assertThat(estado(lector.hacer(get(BASE + "/facturas")))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(BASE + "/facturas/" + id + "/fichero")))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(BASE + "/proveedores/" + proveedor)))).isEqualTo(200);
        assertThat(estado(lector.hacerConCsrf(json(post(BASE + "/facturas/" + id + "/pago"), "{}")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(post(BASE + "/proveedores"), "{\"nombre\": \"X\"}")))).isEqualTo(403);
        assertThat(estado(ajeno.hacer(get(BASE + "/facturas")))).isEqualTo(403);
        assertThat(estado(ajeno.hacer(get(BASE + "/facturas/" + id + "/fichero")))).isEqualTo(403);
    }

    @Test
    void ningunaEntidadVeNiTocaLasFacturasNiLosProveedoresDeOtra() throws Exception {
        String proveedor = proveedor("Proveedor de A", "Suministros");
        String id = idFactura(crearFactura(proveedor, "X-1", hoy(), null, "10.00", null, MuestrasFicheros.pdf()));
        String cuerpo = cuerpoFactura(proveedor, "X-1", hoy(), null, "1.00", null, null, 0L);

        assertThat(error(tesoreroB.hacer(get(BASE + "/facturas/" + id)))).isEqualTo("no_encontrado");
        assertThat(error(tesoreroB.hacer(get(BASE + "/facturas/" + id + "/fichero")))).isEqualTo("no_encontrado");
        assertThat(error(tesoreroB.hacerConCsrf(json(put(BASE + "/facturas/" + id), cuerpo)))).isEqualTo("no_encontrado");
        assertThat(error(tesoreroB.hacerConCsrf(json(post(BASE + "/facturas/" + id + "/pago"), "{}")))).isEqualTo("no_encontrado");
        assertThat(error(tesoreroB.hacerConCsrf(json(post(BASE + "/facturas/" + id + "/anulacion"), "{\"motivo\": \"x\"}"))))
                .isEqualTo("no_encontrado");
        assertThat(error(tesoreroB.hacerConCsrf(ficheroNuevo(id, "f.pdf", MuestrasFicheros.pdf())))).isEqualTo("no_encontrado");
        assertThat(error(tesoreroB.hacer(get(BASE + "/proveedores/" + proveedor)))).isEqualTo("no_encontrado");
        assertThat(error(tesoreroB.hacerConCsrf(json(put(BASE + "/proveedores/" + proveedor),
                "{\"nombre\": \"Mío\", \"version\": 0}")))).isEqualTo("no_encontrado");
        assertThat(error(tesoreroB.hacerConCsrf(json(post(BASE + "/proveedores/" + proveedor + "/archivo"),
                "{\"archivada\": true}")))).isEqualTo("no_encontrado");
        // B no registra facturas con un proveedor ni una categoría de A, ni paga con una cuenta de A.
        assertThat(error(crearFacturaComo(tesoreroB, cuerpo, null))).isEqualTo("proveedor_no_valido");
        String proveedorB = JsonPath.read(cuerpo(tesoreroB.hacerConCsrf(json(post(BASE + "/proveedores"),
                "{\"nombre\": \"Proveedor de B\"}"))), "$.id");
        assertThat(error(crearFacturaComo(tesoreroB, cuerpoFactura(proveedorB, "Y-1", hoy(), null, "1.00",
                categoria("Suministros"), null, null), null))).isEqualTo("categoria_no_valida");
        String categoriaB = JsonPath.<List<String>>read(cuerpo(tesoreroB.hacer(get(BASE + "/categorias-movimiento"))),
                "$[?(@.nombre == 'Suministros')].id").get(0);
        String facturaB = idFactura(crearFacturaComo(tesoreroB, cuerpoFactura(proveedorB, "Y-1", hoy(), null, "1.00",
                categoriaB, null, null), null));
        assertThat(error(tesoreroB.hacerConCsrf(json(post(BASE + "/facturas/" + facturaB + "/pago"),
                "{\"cuentaId\": \"" + cuenta("Caja") + "\"}")))).isEqualTo("cuenta_no_valida");

        String listaB = cuerpo(tesoreroB.hacer(get(BASE + "/facturas")));
        assertThat(listaB).doesNotContain(id).doesNotContain("X-1");
        assertThat(cuerpo(tesoreroB.hacer(get(BASE + "/proveedores")))).doesNotContain(proveedor);
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroB.hacer(get(BASE + "/facturas/resumen-vencimientos"))),
                "$.proximas")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT estado FROM factura_recibida WHERE id = ?", String.class, UUID.fromString(id)))
                .isEqualTo("PENDIENTE");
    }

    // --- Utilidades -------------------------------------------------------------------------------

    private static String hoy() {
        return HOY.toString();
    }

    private long contarMovimientos() {
        return jdbc.queryForObject("SELECT count(*) FROM movimiento WHERE entidad_id = ?", Long.class, entidadA);
    }

    private List<String> correosDeAviso() {
        return jdbc.queryForList("""
                SELECT destinatario FROM correo_saliente WHERE entidad_id = ? AND asunto LIKE 'Facturas por pagar%'
                 ORDER BY creado""", String.class, entidadA);
    }

    private List<String> numeros(String filtro) throws Exception {
        return JsonPath.read(cuerpo(tesorero.hacer(get(BASE + "/facturas" + filtro))), "$.elementos[*].numero");
    }

    private String cuenta(String nombre) throws Exception {
        String lista = cuerpo(tesorero.hacer(get(BASE + "/cuentas")));
        return JsonPath.<List<String>>read(lista, "$[?(@.nombre == '" + nombre + "')].id").get(0);
    }

    private String categoria(String nombre) throws Exception {
        String lista = cuerpo(tesorero.hacer(get(BASE + "/categorias-movimiento")));
        return JsonPath.<List<String>>read(lista, "$[?(@.nombre == '" + nombre + "')].id").get(0);
    }

    private void cambiarApertura(String cuenta, int ejercicio) throws Exception {
        String lista = cuerpo(tesorero.hacer(get(BASE + "/cuentas")));
        String tipo = JsonPath.<List<String>>read(lista, "$[?(@.id == '" + cuenta + "')].tipo").get(0);
        String nombre = JsonPath.<List<String>>read(lista, "$[?(@.id == '" + cuenta + "')].nombre").get(0);
        String uso = JsonPath.<List<String>>read(lista, "$[?(@.id == '" + cuenta + "')].uso").get(0);
        Number version = JsonPath.<List<Number>>read(lista, "$[?(@.id == '" + cuenta + "')].version").get(0);
        MvcResult r = tesorero.hacerConCsrf(json(put(BASE + "/cuentas/" + cuenta), """
                {"tipo": "%s", "nombre": "%s", "uso": "%s", "saldoApertura": 0, "ejercicioApertura": %d, "version": %d}"""
                .formatted(tipo, nombre, uso, ejercicio, version.longValue())));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
    }

    private String proveedor(String nombre, String categoria) throws Exception {
        String cat = categoria == null ? "null" : "\"" + categoria(categoria) + "\"";
        MvcResult r = tesorero.hacerConCsrf(json(post(BASE + "/proveedores"),
                "{\"nombre\": \"" + nombre + "\", \"categoriaId\": " + cat + "}"));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private static String cuerpoFactura(String proveedor, String numero, String emision, String vencimiento,
            String importe, String categoria, String nota, Long version) {
        return """
                {"proveedorId": "%s", "numero": "%s", "fechaEmision": "%s", "fechaVencimiento": %s,
                 "concepto": "Concepto %s", "categoriaId": %s, "importe": %s, "nota": %s, "version": %s}"""
                .formatted(proveedor, numero, emision, vencimiento == null ? "null" : "\"" + vencimiento + "\"", numero,
                        categoria == null ? "null" : "\"" + categoria + "\"", importe,
                        nota == null ? "null" : "\"" + nota + "\"", version == null ? "null" : version);
    }

    private MvcResult crearFactura(String proveedor, String numero, String emision, String vencimiento, String importe,
            String categoria, byte[] fichero) throws Exception {
        return crearFacturaComo(tesorero, cuerpoFactura(proveedor, numero, emision, vencimiento, importe, categoria, null,
                null), fichero);
    }

    private static MvcResult crearFacturaComo(Navegador navegador, String datos, byte[] fichero) throws Exception {
        MockMultipartHttpServletRequestBuilder peticion = multipart(BASE + "/facturas");
        peticion.file(new MockMultipartFile("datos", "", MediaType.APPLICATION_JSON_VALUE,
                datos.getBytes(StandardCharsets.UTF_8)));
        if (fichero != null) {
            String nombre = fichero.length > 0 && fichero[0] == (byte) 0x89 ? "factura.png" : "factura.pdf";
            peticion.file(new MockMultipartFile("fichero", nombre, "application/octet-stream", fichero));
        }
        return navegador.hacerConCsrf(peticion);
    }

    private static MockMultipartHttpServletRequestBuilder ficheroNuevo(String factura, String nombre, byte[] contenido) {
        MockMultipartHttpServletRequestBuilder peticion = multipart(HttpMethod.PUT, BASE + "/facturas/" + factura + "/fichero");
        peticion.file(new MockMultipartFile("fichero", nombre, "application/octet-stream", contenido));
        return peticion;
    }

    private static String idFactura(MvcResult r) throws Exception {
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.factura.id");
    }

    private MvcResult pagar(String factura, String cuerpo) throws Exception {
        return tesorero.hacerConCsrf(json(post(BASE + "/facturas/" + factura + "/pago"), cuerpo));
    }

    private static BigDecimal importe(String json, String ruta) {
        Object valor = JsonPath.read(json, ruta);
        if (valor instanceof List<?> lista) {
            valor = lista.get(0);
        }
        return new BigDecimal(valor.toString());
    }

    private Navegador personaCon(UUID entidad, Persona persona, String... permisos) throws Exception {
        String codigo = "P_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID perfil = UUID.randomUUID();
        jdbc.update("INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable) VALUES (?, ?, ?, ?, 'PERSONALIZADO', true)",
                perfil, entidad, codigo, codigo);
        for (String permiso : permisos) {
            String[] partes = permiso.split(":");
            jdbc.update("INSERT INTO permiso_perfil (id, entidad_id, perfil_id, modulo, nivel) VALUES (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), entidad, perfil, partes[0], partes[1]);
        }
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

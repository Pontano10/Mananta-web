package es.mananta.facturacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.awt.image.BufferedImage;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.jayway.jsonpath.JsonPath;

import es.mananta.AeatSimulada;
import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Facturas con VeriFactu (S43): cadena de registros, envío a Hacienda, PDF con QR, permisos y acceso cruzado. */
class FacturacionIT extends PruebaAccesoCruzado {

    private static final String BASE = "/api/facturacion";
    private static final String FACTURAS = BASE + "/facturas";

    @Autowired
    private EnvioRegistros envio;

    private Navegador tesorero;
    private Navegador tesoreroB;
    private String cifA;
    private int anio;

    @BeforeEach
    void preparar() throws Exception {
        AUTH.olvidarFallos();
        AEAT.reiniciar();
        cifA = fiscal(entidadA);
        fiscal(entidadB);
        tesorero = personaCon(entidadA, "EDITAR");
        tesoreroB = personaCon(entidadB, "EDITAR");
        anio = LocalDate.now(RegistroXml.MADRID).getYear();
    }

    @AfterEach
    void sinRastro() {
        AEAT.reiniciar();
    }

    // --- Recorrido completo ----------------------------------------------------------------------

    @Test
    void emitirEnviarRectificarYAnular() throws Exception {
        String f1 = emitir(tesorero, completa("100", "IVA_21"));
        String detalle = ver(tesorero, f1);
        assertThat((String) JsonPath.read(detalle, "$.numero")).isEqualTo("F-" + anio + "-0001");
        assertThat((String) JsonPath.read(detalle, "$.tipo")).isEqualTo("F1");
        assertThat((Double) JsonPath.read(detalle, "$.total")).isEqualTo(121.0);
        assertThat((String) JsonPath.read(detalle, "$.envio")).isEqualTo("PENDIENTE");
        assertThat((String) JsonPath.read(detalle, "$.destinatario.nif")).isEqualTo("12345678Z");
        // Pendiente de respuesta: ni se rectifica ni se anula.
        assertThat(error(anular(f1))).isEqualTo("factura_sin_respuesta");
        assertThat(error(rectificar(f1, "-20"))).isEqualTo("factura_sin_respuesta");

        String f2 = emitir(tesorero, simplificada("50", "EXENTA_ART_20"));
        assertThat((String) JsonPath.read(ver(tesorero, f2), "$.numero")).isEqualTo("S-" + anio + "-0001");
        enviar();
        assertThat(AEAT.de(cifA)).singleElement().satisfies(m -> {
            EsquemasAeat.validar(m.xml());
            assertThat(m.registros()).hasSize(2);
            assertThat(m.xml()).doesNotContain("Incidencia").contains("<sf:PrimerRegistro>S<");
        });
        assertThat((String) JsonPath.read(ver(tesorero, f1), "$.envio")).isEqualTo("ACEPTADO");

        MvcResult demasiado = rectificar(f1, "-100.01");
        assertThat(estado(demasiado)).isEqualTo(422);
        MvcResult r = rectificar(f1, "-20");
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        assertThat((String) JsonPath.read(cuerpo(r), "$.numero")).isEqualTo("R-" + anio + "-0001");
        assertThat((String) JsonPath.read(cuerpo(r), "$.tipo")).isEqualTo("R1");
        assertThat((Double) JsonPath.read(cuerpo(r), "$.total")).isEqualTo(-24.2);
        assertThat((String) JsonPath.read(cuerpo(r), "$.rectifica.id")).isEqualTo(f1);
        String rectificativa = JsonPath.read(cuerpo(r), "$.id");
        // Lo ya rectificado cuenta: quedan 80 de base.
        assertThat(estado(rectificar(f1, "-80.01"))).isEqualTo(422);
        assertThat(error(anular(f1))).isEqualTo("factura_con_rectificativas");
        enviar();
        assertThat(error(rectificar(rectificativa, "-1"))).isEqualTo("factura_no_rectificable");
        assertThat(estado(anular(rectificativa))).isEqualTo(200);
        assertThat(estado(anular(f1))).isEqualTo(200);
        assertThat(error(anular(f1))).isEqualTo("factura_anulada");
        enviar();
        for (AeatSimulada.Mensaje m : AEAT.de(cifA)) {
            EsquemasAeat.validar(m.xml());
        }
        assertThat(cadena()).containsExactly("1:ALTA:ACEPTADO", "2:ALTA:ACEPTADO", "3:ALTA:ACEPTADO",
                "4:ANULACION:ACEPTADO", "5:ANULACION:ACEPTADO");
        comprobarHuellas();

        String lista = cuerpo(tesorero.hacer(get(FACTURAS)));
        assertThat((Integer) JsonPath.read(lista, "$.total")).isEqualTo(3);
        assertThat((Double) JsonPath.read(lista, "$.importeVigente")).isEqualTo(50.0);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion LIKE 'factura.%'"
                + " AND detalle::text LIKE '%12345678Z%'", Long.class, entidadA)).isZero();
    }

    @Test
    void elPdfLlevaElQrQueSeLeeYLosDatosDeLaFactura() throws Exception {
        String id = emitir(tesorero, """
                {"clave": "%s", "destinatario": {"nombre": "Ana Pérez", "nif": "12345678z", "domicilio": "Calle Mayor 2"},
                 "lineas": [{"descripcion": "Alquiler del salón", "base": "100.10", "tratamiento": "IVA_21"},
                            {"descripcion": "Curso", "base": "50", "tratamiento": "EXENTA_ART_20"}]}"""
                .formatted(UUID.randomUUID()));
        MvcResult r = tesorero.hacer(get(FACTURAS + "/" + id + "/pdf"));
        assertThat(estado(r)).isEqualTo(200);
        assertThat(r.getResponse().getHeader("Cache-Control")).contains("no-store");
        try (PDDocument doc = Loader.loadPDF(r.getResponse().getContentAsByteArray())) {
            String texto = new PDFTextStripper().getText(doc).replaceAll("\\s+", " ");
            assertThat(texto).startsWith("QR tributario:").contains("VERI*FACTU", "F-" + anio + "-0001", cifA, "12345678Z",
                    "Calle Mayor 2", "Alquiler del salón", "IVA 21 %", "21,02 €", "171,12 €", "artículo 20");
            BufferedImage imagen = new PDFRenderer(doc).renderImageWithDPI(0, 150);
            int[] puntos = imagen.getRGB(0, 0, imagen.getWidth(), imagen.getHeight(), null, 0, imagen.getWidth());
            String leido = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(
                    new RGBLuminanceSource(imagen.getWidth(), imagen.getHeight(), puntos))),
                    Map.of(DecodeHintType.TRY_HARDER, true)).getText();
            assertThat(leido).isEqualTo("https://prewww2.aeat.es/wlpl/TIKE-CONT/ValidarQR?nif=" + cifA + "&numserie=F-"
                    + anio + "-0001&fecha=" + RegistroXml.fecha(LocalDate.now(RegistroXml.MADRID)) + "&importe=171.12");
        }
    }

    // --- Validaciones ----------------------------------------------------------------------------

    @Test
    void validacionesAlEmitir() throws Exception {
        assertThat(estado(crear(simplificada("400", "EXENTA_ART_20")))).isEqualTo(201);
        assertThat(campo(crear(simplificada("330.59", "IVA_21")))).isEqualTo("destinatario");
        assertThat(campo(crear(completa("-1", "IVA_21")))).isEqualTo("lineas[0].base");
        assertThat(campo(crear(completa("0", "IVA_21")))).isEqualTo("lineas[0].base");
        assertThat(campo(crear(completa("1", "IVA_21").replace("12345678Z", "12345678A")))).isEqualTo("destinatario.nif");
        assertThat(campo(crear(completa("1", "IVA_21").replace("\"lineas\"",
                "\"fechaOperacion\": \"" + LocalDate.now(RegistroXml.MADRID).plusDays(2) + "\", \"lineas\""))))
                .isEqualTo("fechaOperacion");
        assertThat(estado(crear("{\"clave\": \"" + UUID.randomUUID() + "\", \"lineas\": []}"))).isBetween(400, 422);
        jdbc.update("UPDATE entidad SET direccion = NULL WHERE id = ?", entidadA);
        assertThat(error(crear(simplificada("1", "IVA_21")))).isEqualTo("datos_fiscales_incompletos");
        assertThat((Boolean) JsonPath.read(cuerpo(tesorero.hacer(get(BASE + "/estado"))), "$.datosCompletos")).isFalse();
        // Los intentos fallidos no gastan número ni registro.
        assertThat(cadena()).containsExactly("1:ALTA:PENDIENTE");
    }

    @Test
    void repetirLaClaveNoEmiteOtraFactura() throws Exception {
        String datos = completa("10", "IVA_10");
        assertThat(emitir(tesorero, datos)).isEqualTo(emitir(tesorero, datos));
        assertThat(cadena()).hasSize(1);
    }

    @Test
    void variasPersonasALaVezNoRompenNiLaNumeracionNiLaCadena() throws Exception {
        Navegador otro = personaCon(entidadA, "EDITAR");
        try (var hilos = Executors.newFixedThreadPool(4)) {
            var salida = new CountDownLatch(1);
            List<Future<Integer>> resultados = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                Navegador quien = i % 2 == 0 ? tesorero : otro;
                resultados.add(hilos.submit(() -> {
                    salida.await();
                    return estado(quien.hacerConCsrf(json(post(FACTURAS), simplificada("1", "IVA_4"))));
                }));
            }
            salida.countDown();
            for (Future<Integer> r : resultados) {
                assertThat(r.get()).isEqualTo(201);
            }
        }
        assertThat(jdbc.queryForList("SELECT numero FROM factura_emitida WHERE entidad_id = ? ORDER BY numero",
                String.class, entidadA)).hasSize(12).startsWith("S-" + anio + "-0001").endsWith("S-" + anio + "-0012");
        comprobarHuellas();
    }

    @Test
    void loEmitidoNoSeCambiaNiSeBorraNiDesdeLaBase() throws Exception {
        String id = emitir(tesorero, completa("10", "IVA_10"));
        for (String sql : List.of("UPDATE factura_emitida SET importe_total = 0, base_total = 0, cuota_total = 0",
                "DELETE FROM factura_registro", "UPDATE factura_registro SET huella = repeat('0', 64)",
                "UPDATE factura_emitida_linea SET base = 1", "DELETE FROM factura_emitida_linea")) {
            assertThatThrownBy(() -> jdbc.update(sql + " WHERE entidad_id = ?", entidadA)).as(sql)
                    .hasMessageContaining("no se");
        }
        assertThat(jdbc.queryForObject("SELECT destinatario_nif_cifrado || destinatario_domicilio_cifrado"
                + " FROM factura_emitida WHERE id = ?", String.class, UUID.fromString(id)))
                .doesNotContain("12345678Z", "Mayor");
        assertThat(jdbc.queryForObject("SELECT xml_cifrado FROM factura_registro WHERE entidad_id = ?", String.class,
                entidadA)).doesNotContain("RegistroAlta");
    }

    // --- Envío -----------------------------------------------------------------------------------

    @Test
    void sinConexionSeAvisaSeReintentaConIncidenciaYNoSePierdeNada() throws Exception {
        emitir(tesorero, completa("10", "IVA_10"));
        AEAT.responder(m -> new AeatSimulada.Respuesta(503, "cerrado"));
        envio.enviarTodas();
        String estado = cuerpo(tesorero.hacer(get(BASE + "/estado")));
        assertThat((Integer) JsonPath.read(estado, "$.pendientes")).isEqualTo(1);
        assertThat((String) JsonPath.read(estado, "$.incidencia")).contains("conectar con Hacienda");
        // Antes de que toque, no se reintenta.
        envio.enviarTodas();
        assertThat(AEAT.de(cifA)).hasSize(1);
        jdbc.update("UPDATE factura_cadena SET fallos = 40 WHERE entidad_id = ?", entidadA);
        enviar();
        assertThat(jdbc.queryForObject("SELECT proximo_envio FROM factura_cadena WHERE entidad_id = ?",
                OffsetDateTime.class, entidadA)).isBetween(OffsetDateTime.now().plusMinutes(55),
                        OffsetDateTime.now().plusMinutes(61));
        // Vuelve: Hacienda ya tenía el registro (se perdió la respuesta) y lo dice como duplicado.
        AEAT.responder(m -> AeatSimulada.respuesta(m, "Incorrecto", """
                <sfR:CodigoErrorRegistro>3000</sfR:CodigoErrorRegistro><sfR:RegistroDuplicado>\
                <sf:IdPeticionRegistroDuplicado>1</sf:IdPeticionRegistroDuplicado><sf:EstadoRegistroDuplicado>Correcta\
                </sf:EstadoRegistroDuplicado></sfR:RegistroDuplicado>"""));
        enviar();
        AeatSimulada.Mensaje ultimo = AEAT.de(cifA).getLast();
        EsquemasAeat.validar(ultimo.xml());
        assertThat(ultimo.xml()).contains("<sf:Incidencia>S<");
        assertThat(cadena()).containsExactly("1:ALTA:ACEPTADO");
        estado = cuerpo(tesorero.hacer(get(BASE + "/estado")));
        assertThat((Object) JsonPath.read(estado, "$.incidencia")).isNull();
        assertThat((Integer) JsonPath.read(estado, "$.pendientes")).isZero();
    }

    @Test
    void unDuplicadoAlPrimerIntentoEsUnRechazo() throws Exception {
        String id = emitir(tesorero, completa("10", "IVA_10"));
        AEAT.responder(m -> AeatSimulada.respuesta(m, "Incorrecto", """
                <sfR:CodigoErrorRegistro>3000</sfR:CodigoErrorRegistro><sfR:RegistroDuplicado>\
                <sf:IdPeticionRegistroDuplicado>1</sf:IdPeticionRegistroDuplicado><sf:EstadoRegistroDuplicado>Correcta\
                </sf:EstadoRegistroDuplicado></sfR:RegistroDuplicado>"""));
        enviar();
        assertThat((String) JsonPath.read(ver(tesorero, id), "$.envio")).isEqualTo("RECHAZADO");
    }

    @Test
    void unaRechazadaSeReenviaComoSubsanacionYSeAnulaSinRegistroPrevio() throws Exception {
        String una = emitir(tesorero, completa("10", "IVA_10"));
        String otra = emitir(tesorero, completa("20", "IVA_10"));
        AEAT.responder(m -> AeatSimulada.respuesta(m, "Incorrecto",
                "<sfR:CodigoErrorRegistro>1110</sfR:CodigoErrorRegistro><sfR:DescripcionErrorRegistro>El NIF 12345678Z no "
                        + "está identificado</sfR:DescripcionErrorRegistro>"));
        enviar();
        String detalle = ver(tesorero, una);
        assertThat((String) JsonPath.read(detalle, "$.envio")).isEqualTo("RECHAZADO");
        assertThat((Boolean) JsonPath.read(detalle, "$.sePuedeReenviar")).isTrue();
        assertThat((String) JsonPath.read(detalle, "$.registros[0].codigoError")).isEqualTo("1110");
        assertThat((String) JsonPath.read(detalle, "$.registros[0].error")).isEqualTo("El NIF *** no está identificado");
        assertThat((Integer) JsonPath.read(cuerpo(tesorero.hacer(get(BASE + "/estado"))), "$.rechazados")).isEqualTo(2);

        AEAT.reiniciar();
        assertThat(estado(tesorero.hacerConCsrf(post(FACTURAS + "/" + una + "/reenviar")))).isEqualTo(200);
        assertThat(error(tesorero.hacerConCsrf(post(FACTURAS + "/" + una + "/reenviar"))))
                .isEqualTo("factura_sin_respuesta");
        assertThat(estado(anular(otra))).isEqualTo(200);
        enviar();
        AeatSimulada.Mensaje m = AEAT.de(cifA).getFirst();
        EsquemasAeat.validar(m.xml());
        assertThat(m.xml()).contains("<sf:Subsanacion>S</sf:Subsanacion><sf:RechazoPrevio>X</sf:RechazoPrevio>",
                "<sf:SinRegistroPrevio>S<");
        assertThat(error(tesorero.hacerConCsrf(post(FACTURAS + "/" + una + "/reenviar"))))
                .isEqualTo("factura_no_rechazada");
        assertThat((Integer) JsonPath.read(cuerpo(tesorero.hacer(get(BASE + "/estado"))), "$.rechazados")).isZero();
        comprobarHuellas();
    }

    // --- Permisos y acceso cruzado ---------------------------------------------------------------

    @Test
    void conSoloVerNoSeCambiaNadaYElNifVaTapado() throws Exception {
        String id = emitir(tesorero, completa("10", "IVA_10"));
        Navegador lector = personaCon(entidadA, "VER");
        String detalle = ver(lector, id);
        assertThat((String) JsonPath.read(detalle, "$.destinatario.nif")).isEqualTo("*****678Z");
        assertThat((Object) JsonPath.read(detalle, "$.destinatario.domicilio")).isNull();
        assertThat(estado(lector.hacer(get(FACTURAS + "/" + id + "/pdf")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(post(FACTURAS), completa("1", "IVA_4"))))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(post(FACTURAS + "/" + id + "/reenviar")))).isEqualTo(403);
        assertThat(estado(lector.hacer(get(BASE + "/estado")))).isEqualTo(200);
        String declaracion = cuerpo(lector.hacer(get(BASE + "/declaracion-responsable")));
        assertThat((String) JsonPath.read(declaracion, "$.productor")).isEqualTo("Productor de Prueba SL");
    }

    @Test
    void laEntidadBNoVeNiTocaLasFacturasDeA() throws Exception {
        String id = emitir(tesorero, completa("10", "IVA_10"));
        enviar();
        String ruta = FACTURAS + "/" + id;
        assertThat(estado(tesoreroB.hacer(get(ruta)))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacer(get(ruta + "/pdf")))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(json(post(ruta + "/anular"), "{\"motivo\": \"x\"}")))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(json(post(ruta + "/rectificar"), rectificacion("-1"))))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(post(ruta + "/reenviar")))).isEqualTo(404);
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroB.hacer(get(FACTURAS))), "$.total")).isZero();
        // Cada entidad lleva su numeración y su cadena.
        String deB = emitir(tesoreroB, completa("10", "IVA_10"));
        assertThat((String) JsonPath.read(ver(tesoreroB, deB), "$.numero")).isEqualTo("F-" + anio + "-0001");
        assertThat(cadena()).containsExactly("1:ALTA:ACEPTADO");
    }

    @Test
    void conElModuloApagadoEnLaEntidadNoHayApiPeroLoPendienteSeEnvia() throws Exception {
        emitir(tesorero, completa("10", "IVA_10"));
        jdbc.update("UPDATE entidad_modulo SET activo = false WHERE entidad_id = ?", entidadA);
        assertThat(estado(tesorero.hacer(get(FACTURAS)))).isEqualTo(404);
        enviar();
        assertThat(cadena()).containsExactly("1:ALTA:ACEPTADO");
    }

    // --- Ayudas ----------------------------------------------------------------------------------

    /** Envía ahora, sin esperar el tiempo que pide la AEAT. */
    private void enviar() {
        jdbc.update("UPDATE factura_cadena SET proximo_envio = now() - interval '1 second' WHERE entidad_id = ?", entidadA);
        envio.enviarTodas();
    }

    private List<String> cadena() {
        return jdbc.queryForList("""
                SELECT secuencia || ':' || tipo || ':' || estado FROM factura_registro WHERE entidad_id = ?
                 ORDER BY secuencia""", String.class, entidadA);
    }

    /** Cada registro lleva la huella del anterior, sin huecos ni horas que retrocedan. */
    private void comprobarHuellas() {
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM (SELECT secuencia, huella_anterior, momento,
                         lag(huella) OVER w AS previa, lag(momento) OVER w AS antes, row_number() OVER w AS n
                         FROM factura_registro WHERE entidad_id = ? WINDOW w AS (ORDER BY secuencia)) x
                 WHERE huella_anterior IS DISTINCT FROM previa OR antes > momento OR secuencia <> n""",
                Long.class, entidadA)).isZero();
    }

    private static String completa(String base, String tratamiento) {
        return """
                {"clave": "%s", "destinatario": {"nombre": "Ana Pérez", "nif": "12345678Z", "domicilio": "Calle Mayor 2"},
                 "lineas": [{"descripcion": "Alquiler del salón", "base": "%s", "tratamiento": "%s"}]}"""
                .formatted(UUID.randomUUID(), base, tratamiento);
    }

    private static String simplificada(String base, String tratamiento) {
        return """
                {"clave": "%s", "lineas": [{"descripcion": "Barra", "base": "%s", "tratamiento": "%s"}]}"""
                .formatted(UUID.randomUUID(), base, tratamiento);
    }

    private static String rectificacion(String base) {
        return """
                {"clave": "%s", "causa": "IMPORTE_O_IVA", "motivo": "Descuento",
                 "lineas": [{"descripcion": "Descuento", "base": "%s", "tratamiento": "IVA_21"}]}"""
                .formatted(UUID.randomUUID(), base);
    }

    private MvcResult crear(String datos) throws Exception {
        return tesorero.hacerConCsrf(json(post(FACTURAS), datos));
    }

    private static String emitir(Navegador quien, String datos) throws Exception {
        MvcResult r = quien.hacerConCsrf(json(post(FACTURAS), datos));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private MvcResult rectificar(String id, String base) throws Exception {
        return tesorero.hacerConCsrf(json(post(FACTURAS + "/" + id + "/rectificar"), rectificacion(base)));
    }

    private MvcResult anular(String id) throws Exception {
        return tesorero.hacerConCsrf(json(post(FACTURAS + "/" + id + "/anular"), "{\"motivo\": \"Emitida por error\"}"));
    }

    private static String ver(Navegador quien, String id) throws Exception {
        MvcResult r = quien.hacer(get(FACTURAS + "/" + id));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        return cuerpo(r);
    }

    private String fiscal(UUID entidad) {
        jdbc.update("INSERT INTO entidad_modulo (id, entidad_id, modulo, activo) VALUES (?, ?, 'FACTURACION', true)",
                UUID.randomUUID(), entidad);
        String cif = cifAleatorio();
        jdbc.update("UPDATE entidad SET cif = ?, direccion = 'Calle Aguilar 1', codigo_postal = '14500', "
                + "localidad = 'Puente Genil' WHERE id = ?", cif, entidad);
        return cif;
    }

    private Navegador personaCon(UUID entidad, String nivel) throws Exception {
        String codigo = "P_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID perfil = UUID.randomUUID();
        jdbc.update("INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable) VALUES (?, ?, ?, ?, 'PERSONALIZADO', true)",
                perfil, entidad, codigo, codigo);
        jdbc.update("INSERT INTO permiso_perfil (id, entidad_id, perfil_id, modulo, nivel) VALUES (?, ?, ?, 'FACTURACION', ?)",
                UUID.randomUUID(), entidad, perfil, nivel);
        Persona persona = Persona.nueva("Persona de facturación", "hermano");
        datos.perfil(datos.usuarioEn(persona, entidad), entidad, codigo);
        return entrar(persona, entidad);
    }

    /** CIF de asociación (G) con su dígito de control. */
    private static String cifAleatorio() {
        String digitos = String.format("%07d", java.util.concurrent.ThreadLocalRandom.current().nextInt(10_000_000));
        int suma = 0;
        for (int i = 0; i < 7; i++) {
            int d = digitos.charAt(i) - '0';
            suma += i % 2 == 0 ? (d * 2) / 10 + (d * 2) % 10 : d;
        }
        return "G" + digitos + (10 - suma % 10) % 10;
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder peticion, String cuerpo) {
        return peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    private static int estado(MvcResult resultado) {
        return resultado.getResponse().getStatus();
    }

    private static String cuerpo(MvcResult resultado) throws Exception {
        return resultado.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String error(MvcResult resultado) throws Exception {
        return JsonPath.read(cuerpo(resultado), "$.error");
    }

    private static String campo(MvcResult resultado) throws Exception {
        List<String> campos = JsonPath.read(cuerpo(resultado), "$..campo");
        return campos.isEmpty() ? null : campos.getFirst();
    }
}

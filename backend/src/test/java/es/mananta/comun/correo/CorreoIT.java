package es.mananta.comun.correo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.unit.DataSize;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Mailpit;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.FicheroInfo;
import es.mananta.comun.ficheros.MuestrasFicheros;
import es.mananta.comun.ficheros.PoliticaFicheros;
import es.mananta.comun.ficheros.ServicioFicheros;
import es.mananta.comun.ficheros.TipoFichero;
import es.mananta.comun.multientidad.ContextoEntidad;

/** Cola de correo contra Mailpit real (Testcontainers): envío, marca, reintentos, fallos y ShedLock (S07). */
class CorreoIT extends PruebaAccesoCruzado {

    private static final PoliticaFicheros ADJUNTOS = new PoliticaFicheros("pruebas", DataSize.ofKilobytes(64),
            java.util.Set.of(TipoFichero.PDF));

    private final Mailpit mailpit = new Mailpit(ruta -> urlMailpit(ruta));

    @Autowired
    ServicioCorreo correo;

    @Autowired
    EnvioCorreos envio;

    @Autowired
    ServicioFicheros ficheros;

    @Autowired
    PropiedadesCorreo propiedades;

    @AfterEach
    void sinRechazosNiBloqueos() {
        mailpit.aceptarTodo();
        // Se libera, no se borra: ShedLock recuerda que la fila existe y solo la actualiza.
        jdbc.update("UPDATE shedlock SET lock_until = now() - interval '1 second' WHERE name = ?",
                EnvioCorreos.BLOQUEO);
    }

    @Test
    void unCorreoEncoladoLlegaConLaMarcaDeLaEntidadYSusAdjuntos() {
        String para = direccion();
        FicheroInfo acta = enA(() -> ficheros.guardar(ADJUNTOS, "Acta.pdf",
                new ByteArrayInputStream(MuestrasFicheros.pdf())));

        UUID id = enA(() -> correo.encolar(new CorreoNuevo(para, "Convocatoria de junta", "prueba",
                Map.of("nombrePersona", "Hermano <de> prueba"), List.of(acta.id()))));
        assertThat(estado(id)).isEqualTo("PENDIENTE");
        assertThat(mailpit.mensajesPara(para)).as("encolar no envía").isEmpty();
        String auditado = jdbc.queryForObject("SELECT detalle::text FROM auditoria "
                + "WHERE accion = 'correo.encolar' AND recurso_id = ?", String.class, id.toString());
        assertThat(auditado).contains("\"plantilla\": \"prueba\"").contains("\"adjuntos\": 1")
                .as("sin la dirección ni el asunto").doesNotContain(para).doesNotContain("Convocatoria");

        envio.enviarPendientes();

        assertThat(estado(id)).isEqualTo("ENVIADO");
        List<String> recibidos = mailpit.mensajesPara(para);
        assertThat(recibidos).hasSize(1);
        String mensaje = mailpit.mensaje(recibidos.getFirst());
        assertThat((String) JsonPath.read(mensaje, "$.From.Name")).isEqualTo("Corporación A de prueba vía Mananta");
        assertThat((String) JsonPath.read(mensaje, "$.From.Address")).isEqualTo("no-reply@mananta.test");
        assertThat((List<?>) JsonPath.read(mensaje, "$.ReplyTo")).as("la entidad no tiene Reply-To").isEmpty();
        assertThat((String) JsonPath.read(mensaje, "$.Subject")).isEqualTo("Convocatoria de junta");
        String html = JsonPath.read(mensaje, "$.HTML");
        assertThat(html).contains("Corporación A de prueba").contains(MarcaCorreo.COLOR_MANANTA)
                .contains("Hermano &lt;de&gt; prueba").doesNotContain("<de>");
        assertThat((String) JsonPath.read(mensaje, "$.Text"))
                .contains("Corporación A de prueba").contains("Hermano <de> prueba");
        assertThat((String) JsonPath.read(mensaje, "$.Attachments[0].FileName")).isEqualTo("Acta.pdf");
        assertThat((String) JsonPath.read(mensaje, "$.Attachments[0].ContentType")).isEqualTo("application/pdf");
    }

    @Test
    void unCorreoNoPuedeAdjuntarFicherosDeOtraEntidad() {
        FicheroInfo deB = ContextoEntidad.ejecutarPara(entidadB, () -> ficheros.guardar(ADJUNTOS, "b.pdf",
                new ByteArrayInputStream(MuestrasFicheros.pdf())));
        long antes = contarCorreos();

        assertThatThrownBy(() -> enA(() -> correo.encolar(new CorreoNuevo(direccion(), "Asunto", "prueba",
                Map.of("nombrePersona", "x"), List.of(deB.id())))))
                .isInstanceOf(ExcepcionNegocio.class)
                .hasMessageContaining("no existe");
        assertThat(contarCorreos()).isEqualTo(antes);
    }

    @Test
    void siElAdjuntoDesaparecePorElCaminoElCorreoQuedaFallidoSinBloquearLaCola() {
        String para = direccion();
        FicheroInfo acta = enA(() -> ficheros.guardar(ADJUNTOS, "Acta.pdf",
                new ByteArrayInputStream(MuestrasFicheros.pdf())));
        UUID conAdjunto = enA(() -> correo.encolar(new CorreoNuevo(para, "Con adjunto", "prueba",
                Map.of("nombrePersona", "x"), List.of(acta.id()))));
        UUID sinAdjunto = encolarEnA(para);
        enA(() -> {
            ficheros.borrar(ADJUNTOS, acta.id());
            return null;
        });

        envio.enviarPendientes();

        assertThat(fila(conAdjunto).get("estado")).isEqualTo("FALLIDO");
        assertThat(fila(conAdjunto).get("error")).asString().startsWith("No se pudo preparar");
        assertThat(fila(sinAdjunto).get("estado")).isEqualTo("ENVIADO");
        assertThat(mailpit.mensajesPara(para)).hasSize(1);
    }

    @Test
    void unaEntidadNoVeElEstadoDeLosCorreosDeOtra() {
        UUID id = encolarEnA(direccion());

        assertThat(ContextoEntidad.ejecutarPara(entidadB, () -> correo.estado(id))).isEmpty();
        assertThat(enA(() -> correo.estado(id))).contains(EstadoCorreo.PENDIENTE);
    }

    @Test
    void sinEntidadActivaNoSePuedeEncolar() {
        assertThatThrownBy(() -> correo.encolar(new CorreoNuevo(direccion(), "Asunto", "prueba", Map.of())))
                .isInstanceOf(ExcepcionNegocio.class);
    }

    @Test
    void rechazaDireccionesYAsuntosNoValidos() {
        for (String mala : List.of("sin-arroba", "a@b@c.es", "Nombre <x@ejemplo.test>", "x@ejemplo.test, y@ejemplo.test",
                "x@ejemplo.test\r\nBcc: z@ejemplo.test")) {
            assertThatThrownBy(() -> encolarEnA(mala)).as(mala).isInstanceOf(ExcepcionNegocio.class);
        }
        assertThatThrownBy(() -> enA(() -> correo.encolar(new CorreoNuevo(direccion(), "Asunto\r\nBcc: z@ejemplo.test",
                "prueba", Map.of("nombrePersona", "x")))))
                .isInstanceOf(ExcepcionNegocio.class);
    }

    @Test
    void unFalloTemporalSeReintentaMasTardeSinDuplicar() {
        String para = direccion();
        UUID id = encolarEnA(para);
        mailpit.rechazarDestinatarios(451);

        envio.enviarPendientes();

        Map<String, Object> fila = fila(id);
        assertThat(fila.get("estado")).isEqualTo("PENDIENTE");
        assertThat(fila.get("intentos")).isEqualTo(1);
        assertThat(fila.get("error")).asString().startsWith("SMTP 451");
        assertThat((Boolean) jdbc.queryForObject(
                "SELECT proximo_intento > now() + interval '50 seconds' FROM correo_saliente WHERE id = ?",
                Boolean.class, id)).as("espera antes del siguiente intento").isTrue();

        envio.enviarPendientes();
        assertThat(fila(id).get("intentos")).as("no se reintenta antes de tiempo").isEqualTo(1);

        mailpit.aceptarTodo();
        adelantar(id);
        envio.enviarPendientes();
        envio.enviarPendientes();

        assertThat(fila(id).get("estado")).isEqualTo("ENVIADO");
        assertThat(fila(id).get("intentos")).isEqualTo(2);
        assertThat(mailpit.mensajesPara(para)).as("llega una sola vez").hasSize(1);
    }

    @Test
    void trasElMaximoDeIntentosQuedaFallido() {
        String para = direccion();
        UUID id = encolarEnA(para);
        mailpit.rechazarDestinatarios(451);

        for (int intento = 1; intento <= propiedades.maxIntentos(); intento++) {
            adelantar(id);
            envio.enviarPendientes();
        }

        Map<String, Object> fila = fila(id);
        assertThat(fila.get("estado")).isEqualTo("FALLIDO");
        assertThat(fila.get("intentos")).isEqualTo(propiedades.maxIntentos());

        mailpit.aceptarTodo();
        adelantar(id);
        envio.enviarPendientes();
        assertThat(fila(id).get("estado")).as("un fallido no se vuelve a intentar").isEqualTo("FALLIDO");
        assertThat(mailpit.mensajesPara(para)).isEmpty();
    }

    @Test
    void unRechazoDefinitivoNoSeReintenta() {
        UUID id = encolarEnA(direccion());
        mailpit.rechazarDestinatarios(550);

        envio.enviarPendientes();

        assertThat(fila(id).get("estado")).isEqualTo("FALLIDO");
        assertThat(fila(id).get("intentos")).isEqualTo(1);
        assertThat(fila(id).get("error")).asString().startsWith("SMTP 550");
    }

    @Test
    void conElBloqueoTomadoPorOtraInstanciaLaTareaNoEnvia() {
        String para = direccion();
        UUID id = encolarEnA(para);
        jdbc.update("""
                INSERT INTO shedlock (name, lock_until, locked_at, locked_by)
                VALUES (?, now() + interval '1 hour', now(), 'otra-instancia')
                ON CONFLICT (name) DO UPDATE SET lock_until = EXCLUDED.lock_until, locked_by = EXCLUDED.locked_by
                """, EnvioCorreos.BLOQUEO);

        envio.enviarPendientes();

        assertThat(fila(id).get("estado")).isEqualTo("PENDIENTE");
        assertThat(mailpit.mensajesPara(para)).isEmpty();
    }

    @Test
    void dosEjecucionesSimultaneasNoEnvianElMismoCorreoDosVeces() throws Exception {
        String para = direccion();
        List<UUID> ids = new java.util.ArrayList<>();
        for (int i = 0; i < 30; i++) {
            ids.add(encolarEnA(para));
        }
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService hilos = Executors.newFixedThreadPool(3);
        try {
            List<Future<?>> ejecuciones = new java.util.ArrayList<>();
            for (int i = 0; i < 3; i++) {
                ejecuciones.add(hilos.submit(() -> {
                    salida.await();
                    envio.enviarPendientes();
                    return null;
                }));
            }
            salida.countDown();
            for (Future<?> ejecucion : ejecuciones) {
                ejecucion.get();
            }
            // Lo que quedara (si una ejecución se saltó por el bloqueo) sale en la siguiente.
            envio.enviarPendientes();
        } finally {
            hilos.shutdownNow();
        }

        assertThat(ids).allSatisfy(id -> assertThat(fila(id).get("estado")).isEqualTo("ENVIADO"));
        assertThat(ids).allSatisfy(id -> assertThat(fila(id).get("intentos")).isEqualTo(1));
        assertThat(mailpit.mensajesPara(para)).hasSize(30);
    }

    @Test
    void unEnvioInterrumpidoVuelveALaColaYSeEnvia() {
        String para = direccion();
        UUID id = encolarEnA(para);
        jdbc.update("""
                UPDATE correo_saliente SET estado = 'ENVIANDO', intentos = 1,
                       actualizado = now() - interval '1 hour' WHERE id = ?
                """, id);

        envio.enviarPendientes();

        assertThat(fila(id).get("estado")).isEqualTo("ENVIADO");
        assertThat(mailpit.mensajesPara(para)).hasSize(1);
    }

    @Test
    void laPurgaBorraLosCorreosAntiguosYaTerminados() {
        UUID antiguo = encolarEnA(direccion());
        UUID reciente = encolarEnA(direccion());
        UUID pendienteAntiguo = encolarEnA(direccion());
        jdbc.update("UPDATE correo_saliente SET estado = 'ENVIADO', actualizado = now() - interval '91 days' WHERE id = ?",
                antiguo);
        jdbc.update("UPDATE correo_saliente SET estado = 'ENVIADO' WHERE id = ?", reciente);
        jdbc.update("UPDATE correo_saliente SET actualizado = now() - interval '91 days', "
                + "proximo_intento = now() + interval '1 day' WHERE id = ?", pendienteAntiguo);

        envio.purgar();

        assertThat(contar(antiguo)).isZero();
        assertThat(contar(reciente)).isEqualTo(1);
        assertThat(contar(pendienteAntiguo)).as("lo pendiente no se purga").isEqualTo(1);
    }

    @Test
    void elCorreoDePruebaDeDesarrolloNoExisteFueraDelPerfilDev() throws Exception {
        assertThat(deA.hacerConCsrf(post("/api/dev/correo-prueba")).getResponse().getStatus()).isEqualTo(404);
    }

    private UUID encolarEnA(String para) {
        return enA(() -> correo.encolar(new CorreoNuevo(para, "Aviso de prueba", "prueba",
                Map.of("nombrePersona", "Hermano de prueba"))));
    }

    private <T> T enA(java.util.function.Supplier<T> tarea) {
        return ContextoEntidad.ejecutarPara(entidadA, tarea);
    }

    private static String direccion() {
        return "hermano-" + UUID.randomUUID() + "@ejemplo.test";
    }

    private String estado(UUID id) {
        return (String) fila(id).get("estado");
    }

    private Map<String, Object> fila(UUID id) {
        return jdbc.queryForMap("SELECT estado, intentos, error FROM correo_saliente WHERE id = ?", id);
    }

    private void adelantar(UUID id) {
        jdbc.update("UPDATE correo_saliente SET proximo_intento = now() WHERE id = ?", id);
    }

    private long contarCorreos() {
        return jdbc.queryForObject("SELECT count(*) FROM correo_saliente", Long.class);
    }

    private long contar(UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM correo_saliente WHERE id = ?", Long.class, id);
    }
}

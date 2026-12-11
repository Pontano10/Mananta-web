package es.mananta.comun.correo;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import es.construk.sendmail.BatchOptions;
import es.construk.sendmail.EmailClient;
import es.construk.sendmail.EmailRequest;
import es.construk.sendmail.EmailResult;
import es.construk.sendmail.attachment.AttachmentSource;
import es.construk.sendmail.attachment.AttachmentSources;
import es.construk.sendmail.body.AlternativeBody;
import es.mananta.comun.ficheros.ServicioFicheros;
import es.mananta.comun.multientidad.ContextoEntidad;
import jakarta.mail.internet.InternetAddress;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Tarea que vacía la cola de correo por lotes (ADR-0005).
 *
 * <ol>
 *   <li>Devuelve a la cola los correos que se quedaron en {@code ENVIANDO} porque la instancia que los
 *       enviaba cayó (envío «al menos una vez»: es mejor un aviso repetido que uno perdido).</li>
 *   <li>Toma un lote de pendientes con {@code FOR UPDATE SKIP LOCKED} y los marca {@code ENVIANDO}
 *       sumando un intento, en una transacción corta. Así, aunque dos instancias coincidieran, nunca
 *       toman el mismo correo; ShedLock evita además que coincidan.</li>
 *   <li>Los envía por la misma conexión SMTP y guarda el resultado de cada uno: {@code ENVIADO};
 *       {@code FALLIDO} si el servidor lo rechaza de forma definitiva (5xx) o se agotan los intentos; o
 *       de nuevo {@code PENDIENTE} con una espera exponencial.</li>
 * </ol>
 *
 * Trabaja sobre las filas de todas las entidades con SQL directo (sin el filtro de Hibernate), como
 * pieza de plataforma; los adjuntos se resuelven dentro de la entidad de cada correo.
 */
@Component
class EnvioCorreos {

    static final String BLOQUEO = "envio-correos";

    private static final Logger LOG = LoggerFactory.getLogger(EnvioCorreos.class);
    private static final int LONGITUD_ERROR = 500;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaccion;
    private final EmailClient cliente;
    private final ServicioFicheros ficheros;
    private final PropiedadesCorreo propiedades;

    EnvioCorreos(JdbcTemplate jdbc, TransactionTemplate transaccion, EmailClient cliente, ServicioFicheros ficheros,
            PropiedadesCorreo propiedades) {
        this.jdbc = jdbc;
        this.transaccion = transaccion;
        this.cliente = cliente;
        this.ficheros = ficheros;
        this.propiedades = propiedades;
    }

    /** Ejecución programada; también se llama directamente en las pruebas. */
    @Scheduled(fixedDelayString = "${mananta.correo.intervalo:PT15S}", initialDelayString = "PT20S")
    @SchedulerLock(name = BLOQUEO, lockAtMostFor = "PT10M")
    public void enviarPendientes() {
        recuperarAtascados();
        List<Pendiente> lote = transaccion.execute(estado -> tomarLote());
        if (lote == null || lote.isEmpty()) {
            return;
        }
        enviar(lote);
    }

    /** Borra los correos enviados o fallidos más antiguos que la retención (contienen datos personales). */
    @Scheduled(cron = "${mananta.correo.purga:0 17 3 * * *}", zone = "Europe/Madrid")
    @SchedulerLock(name = "purga-correos", lockAtMostFor = "PT30M")
    public void purgar() {
        int borrados = jdbc.update("""
                DELETE FROM correo_saliente
                 WHERE estado IN ('ENVIADO', 'FALLIDO') AND actualizado < now() - make_interval(secs => ?)
                """, propiedades.retencion().toSeconds());
        if (borrados > 0) {
            LOG.info("Correos antiguos purgados: {}", borrados);
        }
    }

    private void recuperarAtascados() {
        int devueltos = jdbc.update("""
                UPDATE correo_saliente
                   SET estado = CASE WHEN intentos >= ? THEN 'FALLIDO' ELSE 'PENDIENTE' END,
                       error = CASE WHEN intentos >= ? THEN 'Envío interrumpido; agotados los intentos' ELSE error END,
                       proximo_intento = now(),
                       actualizado = now()
                 WHERE estado = 'ENVIANDO' AND actualizado < now() - make_interval(secs => ?)
                """, propiedades.maxIntentos(), propiedades.maxIntentos(), propiedades.envioAtascado().toSeconds());
        if (devueltos > 0) {
            LOG.warn("Correos interrumpidos devueltos a la cola: {}", devueltos);
        }
    }

    private List<Pendiente> tomarLote() {
        return jdbc.query("""
                UPDATE correo_saliente
                   SET estado = 'ENVIANDO', intentos = intentos + 1, actualizado = now()
                 WHERE id IN (SELECT id FROM correo_saliente
                               WHERE estado = 'PENDIENTE' AND proximo_intento <= now()
                               ORDER BY proximo_intento, creado
                               LIMIT ?
                               FOR UPDATE SKIP LOCKED)
                RETURNING id, entidad_id, destinatario, remitente_nombre, responder_a, asunto, cuerpo_html,
                          cuerpo_texto, adjuntos, intentos
                """, EnvioCorreos::pendiente, propiedades.lote());
    }

    private void enviar(List<Pendiente> lote) {
        List<Pendiente> preparados = new ArrayList<>(lote.size());
        List<EmailRequest> peticiones = new ArrayList<>(lote.size());
        for (Pendiente correo : lote) {
            try {
                peticiones.add(peticion(correo));
                preparados.add(correo);
            } catch (RuntimeException e) {
                // Datos que nunca van a funcionar (dirección o adjunto no válidos): no se reintenta.
                LOG.warn("Correo {} descartado al prepararlo: {}", correo.id(), e.getClass().getSimpleName());
                marcarFallido(correo, "No se pudo preparar el correo: " + e.getMessage());
            }
        }
        if (peticiones.isEmpty()) {
            return;
        }
        List<EmailResult> resultados;
        try {
            resultados = cliente.sendBatch(peticiones,
                    BatchOptions.builder().parallelism(Math.min(propiedades.paralelismo(), peticiones.size())).build());
        } catch (RuntimeException e) {
            LOG.warn("Fallo del lote de correo: {}", e.getClass().getSimpleName());
            preparados.forEach(correo -> reintentarOFallar(correo, 0, "Fallo del lote: " + e.getMessage()));
            return;
        }
        int enviados = 0;
        for (int i = 0; i < preparados.size(); i++) {
            Pendiente correo = preparados.get(i);
            EmailResult resultado = resultados.get(i);
            if (resultado.isSuccess()) {
                jdbc.update("""
                        UPDATE correo_saliente
                           SET estado = 'ENVIADO', enviado = now(), id_mensaje = ?, error = NULL, actualizado = now()
                         WHERE id = ?
                        """, recortar(resultado.getMessageId(), 255), correo.id());
                enviados++;
            } else {
                LOG.info("Correo {} no aceptado por el servidor SMTP (código {}, intento {})",
                        correo.id(), resultado.getStatusCode(), correo.intentos());
                reintentarOFallar(correo, resultado.getStatusCode(), resultado.getErrorMessage());
            }
        }
        LOG.info("Lote de correo: {} enviados de {}", enviados, lote.size());
    }

    private EmailRequest peticion(Pendiente correo) {
        EmailRequest.Builder peticion = EmailRequest.builder()
                .from(remitente(correo.remitenteNombre()))
                .to(correo.destinatario())
                .subject(correo.asunto())
                .body(new AlternativeBody(correo.cuerpoTexto(), correo.cuerpoHtml()));
        if (correo.responderA() != null) {
            peticion.replyTo(correo.responderA());
        }
        if (!correo.adjuntos().isEmpty()) {
            peticion.attachments(ContextoEntidad.ejecutarPara(correo.entidadId(), () -> adjuntos(correo)));
        }
        return peticion.build();
    }

    private List<AttachmentSource> adjuntos(Pendiente correo) {
        return correo.adjuntos().stream()
                .map(id -> ficheros.paraAdjuntar(id)
                        .orElseThrow(() -> new IllegalStateException("Adjunto inexistente")))
                .map(fuente -> AttachmentSources.fromStream(fuente.abrir()::get, fuente.info().nombre(),
                        fuente.info().tipoMime()))
                .toList();
    }

    /** {@code "<Entidad> vía Mananta" <no-reply@…>}, con el nombre codificado si no es ASCII. */
    private String remitente(String nombre) {
        try {
            return new InternetAddress(propiedades.remitente(), nombre, StandardCharsets.UTF_8.name()).toString();
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private void reintentarOFallar(Pendiente correo, int codigo, String error) {
        boolean definitivo = codigo >= 500 && codigo < 600;
        String detalle = codigo > 0 ? "SMTP " + codigo + ": " + error : error;
        if (definitivo || correo.intentos() >= propiedades.maxIntentos()) {
            marcarFallido(correo, detalle);
            return;
        }
        Instant proximo = Instant.now().plus(propiedades.esperaTras(correo.intentos()));
        jdbc.update("""
                UPDATE correo_saliente
                   SET estado = 'PENDIENTE', proximo_intento = ?, error = ?, actualizado = now()
                 WHERE id = ?
                """, Timestamp.from(proximo), recortar(detalle, LONGITUD_ERROR), correo.id());
    }

    private void marcarFallido(Pendiente correo, String error) {
        LOG.warn("Correo {} fallido tras {} intentos", correo.id(), correo.intentos());
        jdbc.update("""
                UPDATE correo_saliente SET estado = 'FALLIDO', error = ?, actualizado = now() WHERE id = ?
                """, recortar(error, LONGITUD_ERROR), correo.id());
    }

    private static String recortar(String texto, int maximo) {
        if (texto == null) {
            return null;
        }
        return texto.length() <= maximo ? texto : texto.substring(0, maximo);
    }

    private static Pendiente pendiente(ResultSet fila, int numero) throws SQLException {
        Array adjuntos = fila.getArray("adjuntos");
        List<UUID> ids = adjuntos == null ? List.of() : Arrays.asList((UUID[]) adjuntos.getArray());
        return new Pendiente(
                fila.getObject("id", UUID.class),
                fila.getObject("entidad_id", UUID.class),
                fila.getString("destinatario"),
                fila.getString("remitente_nombre"),
                fila.getString("responder_a"),
                fila.getString("asunto"),
                fila.getString("cuerpo_html"),
                fila.getString("cuerpo_texto"),
                ids,
                fila.getInt("intentos"));
    }

    /** Correo tomado de la cola para enviarlo. */
    record Pendiente(UUID id, UUID entidadId, String destinatario, String remitenteNombre, String responderA,
            String asunto, String cuerpoHtml, String cuerpoTexto, List<UUID> adjuntos, int intentos) {
    }
}

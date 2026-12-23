package es.mananta.facturacion;

import java.io.IOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import es.mananta.comun.cifrado.Cifrador;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.facturacion.RespuestaAeat.EnvioNoProcesado;
import es.mananta.facturacion.api.EstadoEnvioFactura;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Envía a Hacienda los registros pendientes de cada entidad (S43), en orden y respetando la espera que pide la AEAT. Si
 * no contesta, se reintenta cada vez más espaciado, como mucho cada hora, y los registros atrasados van marcados con
 * incidencia (Orden HAC/1177/2024, art. 16). La llamada se hace fuera de cualquier transacción.
 *
 * <p>Un envío cuya respuesta se pierde se repite igual: Hacienda contesta «duplicado» y el registro se da por bueno.
 */
@Component
@ConditionalOnProperty(name = "mananta.facturacion.habilitada", havingValue = "true")
class EnvioRegistros {

    static final int MAXIMO_POR_ENVIO = 1000;
    private static final int MAX_INCIDENCIA = 500;
    private static final Logger LOG = LoggerFactory.getLogger(EnvioRegistros.class);

    private final JdbcClient jdbc;
    private final ClienteAeat aeat;
    private final Cifrador cifrador;
    private final TransactionTemplate transaccion;
    private final String entorno;

    EnvioRegistros(JdbcClient jdbc, ClienteAeat aeat, Cifrador cifrador, PlatformTransactionManager transacciones,
            PropiedadesFacturacion propiedades) {
        this.jdbc = jdbc;
        this.aeat = aeat;
        this.cifrador = cifrador;
        this.transaccion = new TransactionTemplate(transacciones);
        this.entorno = propiedades.entorno().name();
    }

    @Scheduled(fixedDelayString = "${mananta.facturacion.envio-cada:PT20S}")
    @SchedulerLock(name = "facturacion-envio", lockAtMostFor = "PT30M")
    public void enviarTodas() {
        // Aunque la entidad se suspenda o apague el módulo: lo ya facturado hay que declararlo.
        List<UUID> entidades = jdbc.sql("""
                SELECT c.entidad_id FROM factura_cadena c
                 WHERE c.entorno = :t AND c.proximo_envio <= :ahora AND EXISTS (SELECT 1 FROM factura_registro r
                       WHERE r.entorno = c.entorno AND r.entidad_id = c.entidad_id AND r.estado = 'PENDIENTE')
                 ORDER BY c.proximo_envio LIMIT 100""")
                .param("t", entorno).param("ahora", ahora()).query(UUID.class).list();
        for (UUID entidad : entidades) {
            try {
                ContextoEntidad.ejecutarPara(entidad, () -> {
                    enviar(entidad);
                    return null;
                });
            } catch (RuntimeException e) {
                LOG.error("No se pudieron enviar los registros de facturación de una entidad (entidad={})", entidad, e);
            }
        }
    }

    private record Pendiente(UUID id, String numero, boolean anulacion, int intentos, String nif, String nombre,
            String xml) {
    }

    private record Lote(List<Pendiente> registros, boolean incidencia) {
    }

    private void enviar(UUID entidad) {
        Lote lote = transaccion.execute(estado -> preparar(entidad));
        if (lote == null || lote.registros().isEmpty()) {
            return;
        }
        Pendiente primero = lote.registros().getFirst();
        String mensaje = RegistroXml.envio(primero.nif(), primero.nombre(), lote.incidencia(),
                lote.registros().stream().map(p -> cifrador.descifrar(p.xml())).toList());
        try {
            RespuestaAeat respuesta = aeat.enviar(mensaje);
            transaccion.executeWithoutResult(estado -> aplicar(entidad, lote, respuesta));
        } catch (EnvioNoProcesado e) {
            fallo(entidad, e.getMessage());
        } catch (IOException e) {
            LOG.warn("Sin respuesta de la AEAT (entidad={}): {}", entidad, e.toString());
            fallo(entidad, "No se ha podido conectar con Hacienda.");
        }
    }

    /** Lee el lote y cuenta el intento antes de enviar, para reconocer después un duplicado propio. */
    private Lote preparar(UUID entidad) {
        List<Pendiente> pendientes = jdbc.sql("""
                SELECT r.id, f.numero, r.tipo, r.intentos, f.emisor_nif, f.emisor_nombre, r.xml_cifrado
                  FROM factura_registro r
                  JOIN factura_emitida f ON f.entidad_id = r.entidad_id AND f.id = r.factura_id
                 WHERE r.entidad_id = :e AND r.entorno = :t AND r.estado = 'PENDIENTE'
                 ORDER BY r.secuencia LIMIT :l""")
                .param("e", entidad).param("t", entorno).param("l", MAXIMO_POR_ENVIO)
                .query((rs, n) -> new Pendiente(rs.getObject(1, UUID.class), rs.getString(2),
                        "ANULACION".equals(rs.getString(3)), rs.getInt(4), rs.getString(5), rs.getString(6),
                        rs.getString(7)))
                .list();
        if (pendientes.isEmpty()) {
            return null;
        }
        // Un envío es de un solo emisor: si la entidad cambió de CIF, los del nuevo van en el siguiente.
        String nif = pendientes.getFirst().nif();
        List<Pendiente> lote = pendientes.stream().takeWhile(p -> p.nif().equals(nif)).toList();
        jdbc.sql("UPDATE factura_registro SET intentos = intentos + 1 WHERE entidad_id = :e AND id IN (:ids)")
                .param("e", entidad).param("ids", lote.stream().map(Pendiente::id).toList()).update();
        boolean incidencia = jdbc.sql("SELECT fallos > 0 FROM factura_cadena WHERE entidad_id = :e AND entorno = :t")
                .param("e", entidad).param("t", entorno).query(Boolean.class).single();
        return new Lote(lote, incidencia);
    }

    private void aplicar(UUID entidad, Lote lote, RespuestaAeat respuesta) {
        int sinRespuesta = 0;
        for (Pendiente p : lote.registros()) {
            Optional<RespuestaAeat.Linea> linea = respuesta.lineas().stream()
                    .filter(l -> p.numero().equals(l.numero()) && p.anulacion() == l.anulacion()).findFirst();
            if (linea.isEmpty()) {
                sinRespuesta++;
                continue;
            }
            RespuestaAeat.Linea l = linea.get();
            EstadoEnvioFactura resultado = resultado(p, l);
            boolean bien = resultado == EstadoEnvioFactura.ACEPTADO;
            jdbc.sql("""
                    UPDATE factura_registro SET estado = :s, codigo_error = :c, error = :er, csv = :csv, respondido = :m
                     WHERE entidad_id = :e AND id = :id AND estado = 'PENDIENTE'""")
                    .param("s", resultado.name()).param("c", bien ? null : l.codigo()).param("er", bien ? null : l.error())
                    .param("csv", respuesta.csv()).param("m", ahora()).param("e", entidad).param("id", p.id()).update();
        }
        if (sinRespuesta == lote.registros().size()) {
            fallo(entidad, "La respuesta de Hacienda no se entiende.");
            return;
        }
        jdbc.sql("""
                UPDATE factura_cadena SET fallos = 0, incidencia = NULL, ultimo_envio = :m, proximo_envio = :p
                 WHERE entidad_id = :e AND entorno = :t""")
                .param("m", ahora()).param("p", ahora().plusSeconds(respuesta.espera())).param("e", entidad)
                .param("t", entorno).update();
    }

    /**
     * Un «duplicado» solo es nuestro si ya se había intentado enviar antes; si no, alguien ha facturado con ese número
     * desde otro programa y hay que verlo.
     */
    private static EstadoEnvioFactura resultado(Pendiente p, RespuestaAeat.Linea l) {
        if (l.estado() != EstadoEnvioFactura.RECHAZADO || l.duplicado() == null || p.intentos() == 0) {
            return l.estado();
        }
        return switch (l.duplicado()) {
            case "Anulada" -> p.anulacion() ? EstadoEnvioFactura.ACEPTADO : EstadoEnvioFactura.RECHAZADO;
            case "Correcta" -> p.anulacion() ? EstadoEnvioFactura.RECHAZADO : EstadoEnvioFactura.ACEPTADO;
            case "AceptadaConErrores" ->
                p.anulacion() ? EstadoEnvioFactura.RECHAZADO : EstadoEnvioFactura.ACEPTADO_CON_ERRORES;
            default -> EstadoEnvioFactura.RECHAZADO;
        };
    }

    private void fallo(UUID entidad, String motivo) {
        jdbc.sql("""
                UPDATE factura_cadena SET fallos = fallos + 1, incidencia = :i,
                       proximo_envio = CAST(:m AS timestamptz)
                                       + make_interval(secs => LEAST(3600, 60 * power(2, LEAST(fallos, 6))))
                 WHERE entidad_id = :e AND entorno = :t""")
                .param("i", RegistroXml.recortar(motivo, MAX_INCIDENCIA)).param("m", ahora()).param("e", entidad)
                .param("t", entorno).update();
    }

    private static OffsetDateTime ahora() {
        return Instant.now().atOffset(ZoneOffset.UTC);
    }
}

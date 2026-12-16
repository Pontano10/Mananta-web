package es.mananta.comun.seguridad;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.cifrado.HuellaBusqueda;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Límite de peticiones por minuto sin estado en memoria (S26): un contador por clave y minuto en la tabla
 * {@code limite_ventana}, que vale para cualquier número de instancias. Pensado para endpoints sin sesión,
 * donde no se puede contar en la auditoría por usuario. La clave nunca lleva datos personales en claro:
 * para una IP se usa {@link #claveIp}.
 */
@Component
public class LimitadorPeticiones {

    private static final Logger LOG = LoggerFactory.getLogger(LimitadorPeticiones.class);
    private static final int LONGITUD_CLAVE = 120;

    private final JdbcTemplate jdbc;
    private final HuellaBusqueda huellas;

    LimitadorPeticiones(JdbcTemplate jdbc, HuellaBusqueda huellas) {
        this.jdbc = jdbc;
        this.huellas = huellas;
    }

    /**
     * Suma una petición en el minuto actual y dice si sigue dentro del límite. Va en su propia transacción
     * para que cuente aunque la operación de quien llama falle.
     *
     * @return {@code true} si con esta petición no se pasa de {@code maximoPorMinuto}
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean permitir(String clave, int maximoPorMinuto) {
        if (clave == null || clave.isBlank() || clave.length() > LONGITUD_CLAVE) {
            throw new IllegalArgumentException("Clave de límite no válida");
        }
        Instant ventana = Instant.now().truncatedTo(ChronoUnit.MINUTES);
        Integer cuenta = jdbc.queryForObject("""
                INSERT INTO limite_ventana (clave, ventana, cuenta) VALUES (?, ?, 1)
                ON CONFLICT (clave, ventana) DO UPDATE SET cuenta = limite_ventana.cuenta + 1
                RETURNING cuenta
                """, Integer.class, clave, java.sql.Timestamp.from(ventana));
        return cuenta != null && cuenta <= maximoPorMinuto;
    }

    /** Clave para limitar por IP: el ámbito y el HMAC de la dirección, nunca la dirección. */
    public String claveIp(String ambito, String ip) {
        return ambito + ":" + huellas.huella("ip", ip == null ? "" : ip).substring(0, 32);
    }

    /** Borra los contadores de hace más de una hora. */
    @Scheduled(cron = "${mananta.limites.purga:0 */15 * * * *}", zone = "Europe/Madrid")
    @SchedulerLock(name = "purga-limites", lockAtMostFor = "PT5M")
    public void purgar() {
        int borrados = jdbc.update("DELETE FROM limite_ventana WHERE ventana < now() - interval '1 hour'");
        if (borrados > 0) {
            LOG.debug("Contadores de límite purgados: {}", borrados);
        }
    }
}

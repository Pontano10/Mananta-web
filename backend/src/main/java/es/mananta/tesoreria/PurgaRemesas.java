package es.mananta.tesoreria;

import java.time.LocalDate;
import java.time.ZoneId;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Retención de las remesas SEPA (S44). Pasados {@code mananta.privacidad.meses-remesa} meses (14 por defecto: los
 * 13 que tiene el deudor para reclamar un adeudo no autorizado, RDL 19/2018 art. 43, y uno de margen) desde la fecha
 * de cobro, se borran el fichero pain.008 y la copia del IBAN de cada adeudo. Lo contable (importes, recibos,
 * referencias y los cuatro últimos dígitos) se queda. Recorre todas las entidades: es una tarea de plataforma.
 */
@Component
class PurgaRemesas {

    static final String BLOQUEO = "purga-remesas";
    private static final Logger LOG = LoggerFactory.getLogger(PurgaRemesas.class);
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final JdbcClient jdbc;
    private final int meses;

    PurgaRemesas(JdbcClient jdbc, @Value("${mananta.privacidad.meses-remesa:14}") int meses) {
        if (meses < 14 || meses > 120) {
            throw new IllegalStateException("mananta.privacidad.meses-remesa debe estar entre 14 y 120");
        }
        this.jdbc = jdbc;
        this.meses = meses;
    }

    @Scheduled(cron = "${mananta.privacidad.purga-remesas-cron:0 52 3 * * *}", zone = "Europe/Madrid")
    @SchedulerLock(name = BLOQUEO, lockAtMostFor = "PT30M")
    public void procesar() {
        int purgadas = purgar(LocalDate.now(MADRID));
        if (purgadas > 0) {
            LOG.info("Remesas antiguas sin fichero ni IBAN: {}", purgadas);
        }
    }

    /** Purga las remesas cobradas antes de {@code hoy} menos el plazo; devuelve cuántas. */
    @Transactional
    int purgar(LocalDate hoy) {
        return jdbc.sql("""
                WITH viejas AS (
                    UPDATE remesa SET xml_cifrado = NULL, datos_purgados_el = now()
                     WHERE datos_purgados_el IS NULL AND fecha_cobro < :limite
                    RETURNING entidad_id, id),
                adeudos AS (
                    UPDATE remesa_adeudo a SET iban_cifrado = NULL FROM viejas v
                     WHERE a.entidad_id = v.entidad_id AND a.remesa_id = v.id
                    RETURNING a.id)
                SELECT count(*) FROM viejas""")
                .param("limite", hoy.minusMonths(meses)).query(Integer.class).single();
    }
}

package es.mananta.suscripcion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Revisión horaria de los impagos (S40): abre los nuevos y avisa, repite los avisos, pasa a solo lectura al acabar la
 * gracia y reactiva las que ya han pagado. Corre cada hora por si el servidor estaba parado y es idempotente.
 */
@Component
class RevisionImpagos {

    static final String BLOQUEO = "revision-impagos";
    private static final Logger LOG = LoggerFactory.getLogger(RevisionImpagos.class);

    private final ImpagosService impagos;

    RevisionImpagos(ImpagosService impagos) {
        this.impagos = impagos;
    }

    @Scheduled(cron = "${mananta.suscripcion.impagos-cron:0 20 * * * *}", zone = "Europe/Madrid")
    @SchedulerLock(name = BLOQUEO, lockAtMostFor = "PT30M")
    public void procesar() {
        int revisadas = impagos.revisarTodas(SuscripcionService.hoy());
        if (revisadas > 0) {
            LOG.info("Impagos revisados: {} entidades", revisadas);
        }
    }
}

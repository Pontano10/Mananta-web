package es.mananta.censo;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import es.mananta.comun.multientidad.ContextoEntidad;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Tarea diaria (S44): anonimiza las fichas suprimidas cuyo plazo de conservación ya acabó. Idempotente; cada ficha
 * va en su propia transacción y con su entidad abierta, así un fallo no detiene las demás.
 */
@Component
class AnonimizacionHermanos {

    static final String BLOQUEO = "anonimizacion-hermanos";
    private static final Logger LOG = LoggerFactory.getLogger(AnonimizacionHermanos.class);
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final ProteccionDatosService proteccion;

    AnonimizacionHermanos(ProteccionDatosService proteccion) {
        this.proteccion = proteccion;
    }

    @Scheduled(cron = "${mananta.privacidad.anonimizacion-cron:0 47 3 * * *}", zone = "Europe/Madrid")
    @SchedulerLock(name = BLOQUEO, lockAtMostFor = "PT30M")
    public void procesar() {
        anonimizarVencidas(LocalDate.now(MADRID));
    }

    /** Anonimiza las fichas cuyo plazo acabó antes de {@code hoy}; devuelve cuántas. */
    int anonimizarVencidas(LocalDate hoy) {
        int hechas = 0;
        for (UUID[] par : proteccion.vencidas(hoy)) {
            try {
                if (Boolean.TRUE.equals(ContextoEntidad.ejecutarPara(par[0], () -> proteccion.anonimizar(par[1])))) {
                    hechas++;
                }
            } catch (RuntimeException e) {
                LOG.warn("No se pudo anonimizar una ficha suprimida (entidad={}, ficha={})", par[0], par[1], e);
            }
        }
        if (hechas > 0) {
            LOG.info("Fichas suprimidas anonimizadas al acabar su plazo: {}", hechas);
        }
        return hechas;
    }
}

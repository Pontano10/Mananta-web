package es.mananta.suscripcion;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.EstadoEntidad;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Paso automático de {@code PRUEBA} a {@code ACTIVA} (S38): el día siguiente al fin de la prueba la entidad pasa a
 * activa, se anota {@code activa_desde} y queda en la auditoría como un cambio de estado hecho por el sistema. Corre
 * cada hora (por si el servidor estaba parado a medianoche) y es idempotente: la entidad se bloquea y solo cambia si
 * sigue en prueba vencida.
 */
@Component
class FinDePrueba {

    static final String MOTIVO = "Fin del periodo de prueba";
    static final String BLOQUEO = "fin-de-prueba";
    private static final Logger LOG = LoggerFactory.getLogger(FinDePrueba.class);

    private final EntidadService entidades;
    private final SuscripcionService suscripciones;
    private final Auditor auditor;
    private final TransactionTemplate transaccion;

    FinDePrueba(EntidadService entidades, SuscripcionService suscripciones, Auditor auditor,
            PlatformTransactionManager transacciones) {
        this.entidades = entidades;
        this.suscripciones = suscripciones;
        this.auditor = auditor;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    @Scheduled(cron = "${mananta.suscripcion.fin-prueba-cron:0 5 * * * *}", zone = "Europe/Madrid")
    @SchedulerLock(name = BLOQUEO, lockAtMostFor = "PT30M")
    public void procesar() {
        activarVencidas(SuscripcionService.hoy());
    }

    /** Activa las entidades cuya prueba terminó antes de {@code hoy} y devuelve cuántas. */
    int activarVencidas(LocalDate hoy) {
        int activadas = 0;
        for (UUID id : entidades.pruebasVencidas(hoy)) {
            try {
                Boolean hecho = ContextoEntidad.ejecutarPara(id, () -> transaccion.execute(estado -> activar(id, hoy)));
                if (Boolean.TRUE.equals(hecho)) {
                    activadas++;
                }
            } catch (RuntimeException e) {
                LOG.warn("No se pudo activar una entidad al acabar su prueba (entidad={})", id, e);
            }
        }
        if (activadas > 0) {
            LOG.info("Entidades activadas al acabar su prueba: {}", activadas);
        }
        return activadas;
    }

    private boolean activar(UUID id, LocalDate hoy) {
        LocalDate fin = entidades.activarPruebaVencida(id, hoy, MOTIVO).orElse(null);
        if (fin == null) {
            return false;
        }
        // Activa desde el día siguiente al fin de la prueba, aunque la tarea corra más tarde (servidor parado, fallo).
        suscripciones.registrarCambioEstado(id, EstadoEntidad.PRUEBA, EstadoEntidad.ACTIVA, fin.plusDays(1));
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("anterior", EstadoEntidad.PRUEBA);
        detalle.put("nuevo", EstadoEntidad.ACTIVA);
        detalle.put("motivo", MOTIVO);
        detalle.put("automatico", true);
        auditor.registrar("entidad.cambiar_estado", "entidad", id, detalle);
        return true;
    }
}

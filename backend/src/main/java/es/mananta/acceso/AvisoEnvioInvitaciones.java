package es.mananta.acceso;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tras confirmar una invitación nueva, reenviada o anulada, la envía en el momento. Es una clase aparte
 * para llamar a {@link EnvioInvitaciones#procesar()} a través de su proxy (y de su bloqueo ShedLock).
 */
@Component
class AvisoEnvioInvitaciones {

    private static final Logger LOG = LoggerFactory.getLogger(AvisoEnvioInvitaciones.class);

    private final EnvioInvitaciones envio;

    AvisoEnvioInvitaciones(EnvioInvitaciones envio) {
        this.envio = envio;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void alConfirmar(InvitacionService.InvitacionesEnCola aviso) {
        try {
            envio.procesar();
        } catch (RuntimeException e) {
            // La invitación ya está guardada: la siguiente pasada del planificador la reintenta.
            LOG.warn("Envío inmediato de invitaciones fallido: {}", e.getClass().getSimpleName());
        }
    }
}

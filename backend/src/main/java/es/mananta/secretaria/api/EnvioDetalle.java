package es.mananta.secretaria.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Envío con sus elementos y el registro de cada destinatario (S26). */
public record EnvioDetalle(UUID id, Instant creado, String asunto, String mensaje, int diasValidez,
        LocalDate caducaEl, Instant revocadoEn, List<ElementoEnvioVista> elementos,
        List<DestinatarioEnvioVista> destinatarios) {
}

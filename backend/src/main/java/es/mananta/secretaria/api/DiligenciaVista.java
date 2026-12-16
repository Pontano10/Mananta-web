package es.mananta.secretaria.api;

import java.time.Instant;
import java.util.UUID;

/** Diligencia añadida a un acta aprobada (S25). */
public record DiligenciaVista(UUID id, String texto, Instant creado) {
}

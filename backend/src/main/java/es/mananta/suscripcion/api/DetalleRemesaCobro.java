package es.mananta.suscripcion.api;

import java.time.Instant;
import java.util.List;

/** Remesa de Mananta con sus cargos (S39). */
public record DetalleRemesaCobro(RemesaCobroResumen remesa, Instant descargada, Instant cargada, Instant anulada,
        String motivoAnulacion, List<AdeudoCobro> adeudos) {
}

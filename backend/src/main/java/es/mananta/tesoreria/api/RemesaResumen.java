package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Una remesa en el listado. */
public record RemesaResumen(UUID id, String referencia, FormaEnvioRemesa formaEnvio, LocalDate fechaCobro,
        EstadoRemesa estado, int adeudos, int recibos, BigDecimal total, Instant creado) {
}

package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Una remesa con sus adeudos y recibos. {@code cargable}: ya ha llegado la fecha de cobro y sigue generada.
 * {@code devueltos} e {@code importeDevuelto}: cargos devueltos por el banco (S31).
 */
public record DetalleRemesa(UUID id, String referencia, FormaEnvioRemesa formaEnvio, LocalDate fechaCobro,
        LocalDate hasta, EstadoRemesa estado, int adeudos, int recibos, BigDecimal total, Instant creado,
        Instant cargada, Instant anulada, String motivoAnulacion, boolean cargable, List<AdeudoRemesa> lista,
        int devueltos, BigDecimal importeDevuelto) {
}

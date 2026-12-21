package es.mananta.suscripcion.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

/** Fila del listado de remesas de Mananta (S39). */
public record RemesaCobroResumen(UUID id, String referencia, YearMonth mes, LocalDate fechaCobro,
        EstadoRemesaCobro estado, int adeudos, int cuotas, BigDecimal total, int devueltos,
        BigDecimal importeDevuelto, Instant creado) {
}

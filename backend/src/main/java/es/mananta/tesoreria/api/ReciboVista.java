package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record ReciboVista(UUID id, int ejercicio, String numero, UUID hermanoId, Integer hermanoNumero,
        String hermanoNombre, UUID pagadorId, String pagadorNombre, String concepto, BigDecimal importe,
        boolean prorrateado, FormaPago formaPago, EstadoRecibo estado, LocalDate fechaInicio, LocalDate fechaFin,
        String tipo) {
}

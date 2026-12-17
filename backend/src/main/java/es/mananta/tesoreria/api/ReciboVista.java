package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Un recibo. {@code version} se devuelve al cobrar o anular para detectar cambios simultáneos (S29).
 * {@code motivoDevolucion}: código del banco si está devuelto (S31).
 */
public record ReciboVista(UUID id, int ejercicio, String numero, UUID hermanoId, Integer hermanoNumero,
        String hermanoNombre, UUID pagadorId, String pagadorNombre, String concepto, BigDecimal importe,
        boolean prorrateado, FormaPago formaPago, EstadoRecibo estado, LocalDate fechaInicio, LocalDate fechaFin,
        String tipo, BigDecimal importeCobrado, BigDecimal pendiente, long version, String motivoDevolucion) {
}

package es.mananta.tesoreria.api;

import java.math.BigDecimal;

/** Facturas pendientes vencidas y que vencen dentro del plazo de aviso ({@code dias}). */
public record ResumenVencimientos(long vencidas, BigDecimal importeVencido, long proximas, BigDecimal importeProximo,
        int dias) {
}

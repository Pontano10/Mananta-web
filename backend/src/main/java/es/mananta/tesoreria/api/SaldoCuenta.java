package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.UUID;

/** Saldo de una cuenta en un ejercicio: inicial, entradas, salidas (traspasos incluidos) y final. */
public record SaldoCuenta(UUID cuentaId, String nombre, TipoCuentaTesoreria tipo, boolean archivada,
        BigDecimal inicial, BigDecimal entradas, BigDecimal salidas, BigDecimal saldoFinal) {
}

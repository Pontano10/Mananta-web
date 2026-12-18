package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Cuenta de tesorería con su saldo de hoy. El IBAN va siempre enmascarado. {@code aperturaEditable} indica si el
 * saldo de apertura aún se puede cambiar (su ejercicio de apertura sigue abierto).
 */
public record CuentaTesoreriaVista(UUID id, TipoCuentaTesoreria tipo, String nombre, String ibanEnmascarado,
        UsoCuenta uso, String codigoPgc, BigDecimal saldoApertura, int ejercicioApertura,
        String ejercicioAperturaEtiqueta, boolean aperturaEditable, boolean archivada, BigDecimal saldo,
        long version) {
}

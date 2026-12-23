package es.mananta.facturacion.api;

import java.math.BigDecimal;

/** IVA de una línea (S43): tipo general, reducido, superreducido o exenta del art. 20 de la Ley del IVA. */
public enum TratamientoIva {
    IVA_21("21.00"),
    IVA_10("10.00"),
    IVA_4("4.00"),
    EXENTA_ART_20(null);

    private final BigDecimal tipo;

    TratamientoIva(String tipo) {
        this.tipo = tipo == null ? null : new BigDecimal(tipo);
    }

    /** Porcentaje; {@code null} si está exenta. */
    public BigDecimal tipo() {
        return tipo;
    }

    public boolean exenta() {
        return tipo == null;
    }
}

package es.mananta.facturacion.api;

/** Tipos de factura de la AEAT que emite Mananta (S43). La letra es la serie de numeración. */
public enum TipoFactura {
    /** Completa. */
    F1("F"),
    /** Simplificada: sin destinatario, hasta 400 € con IVA. */
    F2("S"),
    /** Rectificativa por error fundado en derecho o cambio de la base (art. 80 Uno, Dos y Seis LIVA). */
    R1("R"),
    /** Rectificativa por el resto de causas. */
    R4("R"),
    /** Rectificativa de una simplificada. */
    R5("R");

    private final String serie;

    TipoFactura(String serie) {
        this.serie = serie;
    }

    public String serie() {
        return serie;
    }

    public boolean simplificada() {
        return this == F2 || this == R5;
    }

    public boolean rectificativa() {
        return this == R1 || this == R4 || this == R5;
    }
}

package es.mananta.tesoreria.api;

/** En cuántos plazos se cobra la cuota anual (S27). */
public enum Fraccionamiento {
    ANUAL(1),
    SEMESTRAL(2),
    TRIMESTRAL(4),
    MENSUAL(12);

    private final int plazos;

    Fraccionamiento(int plazos) {
        this.plazos = plazos;
    }

    public int plazos() {
        return plazos;
    }

    /** Meses que cubre cada plazo. */
    public int mesesPlazo() {
        return 12 / plazos;
    }
}

package es.mananta.censo.api;

/** Columnas que se pueden elegir para el listado PDF del censo (S19), con su peso de ancho. */
public enum ColumnaListado {
    NUMERO(0.6f),
    NOMBRE(2.4f),
    DNI(1.1f),
    FECHA_NACIMIENTO(1f),
    EDAD(0.6f),
    FECHA_ALTA(1f),
    ANTIGUEDAD(0.9f),
    ESTADO(0.7f),
    CATEGORIA(1f),
    TELEFONO(1f),
    EMAIL(1.9f),
    DIRECCION(2.6f),
    PAGADOR(1.7f),
    ACCESO(1f);

    /** Columnas por defecto. */
    public static final java.util.List<ColumnaListado> POR_DEFECTO = java.util.List.of(NUMERO, NOMBRE, FECHA_ALTA, ANTIGUEDAD);
    /** Máximo de columnas por listado. */
    public static final int MAXIMO = 8;
    /** A partir de este número de columnas, el listado sale apaisado. */
    public static final int APAISADO_DESDE = 6;

    private final float peso;

    ColumnaListado(float peso) {
        this.peso = peso;
    }

    public float peso() {
        return peso;
    }
}

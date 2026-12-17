package es.mananta.tesoreria.api;

/**
 * Por qué una operación del fichero de devoluciones no se aplica (S31). {@code NO_ENCONTRADO}: la remesa o el cargo
 * no son de esta entidad o no existen; {@code REMESA_RECHAZADA}: el banco rechazó la remesa entera (se anula en
 * Remesas).
 */
public enum TipoIncidenciaDevolucion {
    NO_ENCONTRADO, REMESA_NO_CARGADA, REMESA_ANULADA, YA_DEVUELTO, IMPORTE_DISTINTO, REPETIDA, REMESA_RECHAZADA
}

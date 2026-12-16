package es.mananta.tesoreria.api;

/**
 * Estado de un recibo (S29). Lo calcula el servicio a partir de los cobros vigentes. {@code REMESADO}: está en una
 * remesa generada y aún no cargada (S30). S31 añadirá {@code DEVUELTO}.
 */
public enum EstadoRecibo {
    PENDIENTE, PARCIAL, COBRADO, ANULADO, REMESADO
}

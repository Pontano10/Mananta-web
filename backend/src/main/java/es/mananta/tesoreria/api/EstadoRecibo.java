package es.mananta.tesoreria.api;

/**
 * Estado de un recibo (S29). Lo calcula el servicio a partir de los cobros vigentes. {@code REMESADO}: está en una
 * remesa generada y aún no cargada (S30). {@code DEVUELTO}: el banco devolvió su adeudo (S31); no entra solo en otra
 * remesa hasta que se vuelve a remesar.
 */
public enum EstadoRecibo {
    PENDIENTE, PARCIAL, COBRADO, ANULADO, REMESADO, DEVUELTO
}

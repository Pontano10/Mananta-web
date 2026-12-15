package es.mananta.tablon.api;

/** Estado de un anuncio (S21). «Caducado» no es un estado: se calcula con la fecha de caducidad. */
public enum EstadoAnuncio {
    BORRADOR,
    PUBLICADO,
    RETIRADO
}

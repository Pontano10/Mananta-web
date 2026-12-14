package es.mananta.comun.ficheros;

import java.io.InputStream;

/** Fichero abierto para leer. Quien lo recibe cierra {@link #contenido()} (o lo hace la respuesta HTTP). */
public record ContenidoFichero(FicheroInfo info, InputStream contenido) {
}

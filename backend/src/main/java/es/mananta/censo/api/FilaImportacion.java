package es.mananta.censo.api;

/**
 * Vista previa de una fila del fichero (S18).
 *
 * @param numero número de hermano que tendrá (el del fichero o el siguiente libre), el que ya tiene si
 *               está en el censo, o {@code null} si la fila tiene errores y no lo trae
 */
public record FilaImportacion(int fila, Integer numero, String nombre, ResultadoFila resultado) {
}

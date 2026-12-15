package es.mananta.censo.api;

/**
 * Error de una fila del fichero de importación (S18). Nunca lleva el valor de la celda, para no devolver
 * DNI ni cuentas: la fila y la columna bastan para encontrarlo.
 *
 * @param fila    número de fila en la hoja (el encabezado es la 1)
 * @param columna código de la columna ({@code nombre}, {@code fechaNacimiento}…)
 * @param codigo  motivo estable, que la interfaz traduce ({@code obligatorio}, {@code formato_fecha}…)
 */
public record ErrorImportacion(int fila, String columna, String codigo) {
}

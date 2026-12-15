package es.mananta.censo.api;

import java.util.List;

/**
 * Resultado de validar un fichero de importación del censo (S18). No se ha guardado nada.
 *
 * @param huella      SHA-256 del fichero; hay que enviarla al confirmar para importar ese mismo fichero
 * @param filas       filas de datos leídas
 * @param nuevas      filas que se darán de alta
 * @param omitidas    filas de hermanos que ya están en el censo
 * @param conErrores  filas con algún error
 * @param errores     errores por fila y columna (los 1.000 primeros)
 * @param vistaPrevia todas las filas con su resultado
 */
public record InformeImportacion(String huella, int filas, int nuevas, int omitidas, int conErrores,
        List<ErrorImportacion> errores, List<FilaImportacion> vistaPrevia) {

    public boolean valido() {
        return conErrores == 0;
    }
}

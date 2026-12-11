package es.mananta.comun.multientidad;

/**
 * Intento de leer o escribir un dato de una entidad distinta de la activa. Se responde {@code 404},
 * igual que un recurso inexistente, y se registra en el log de seguridad.
 */
public class AccesoCruzadoException extends RuntimeException {

    private final String operacion;
    private final String recurso;

    /**
     * @param operacion {@code leer}, {@code insertar}, {@code modificar} o {@code borrar}
     * @param recurso   tipo de dato (nombre simple de la clase), sin identificadores ni valores
     */
    public AccesoCruzadoException(String operacion, String recurso) {
        super("Acceso cruzado entre entidades: " + operacion + " " + recurso);
        this.operacion = operacion;
        this.recurso = recurso;
    }

    public String operacion() {
        return operacion;
    }

    public String recurso() {
        return recurso;
    }
}

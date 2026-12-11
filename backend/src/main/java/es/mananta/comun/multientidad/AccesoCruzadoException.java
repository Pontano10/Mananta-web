package es.mananta.comun.multientidad;

import java.util.UUID;

/**
 * Intento de leer o escribir un dato de una entidad distinta de la activa. Se responde {@code 404},
 * igual que un recurso inexistente, y se registra en el log de seguridad y en la auditoría.
 */
public class AccesoCruzadoException extends RuntimeException {

    private final String operacion;
    private final String recurso;
    private final UUID entidadDelDato;

    public AccesoCruzadoException(String operacion, String recurso, UUID entidadDelDato) {
        super("Acceso cruzado entre entidades: " + operacion);
        this.operacion = operacion;
        this.recurso = recurso;
        this.entidadDelDato = entidadDelDato;
    }

    /** {@code leer}, {@code insertar}, {@code modificar} o {@code borrar}. */
    public String operacion() {
        return operacion;
    }

    /** Tipo de dato (nombre de la clase de la entidad JPA). */
    public String recurso() {
        return recurso;
    }

    /** Entidad a la que pertenece el dato, o {@code null} si no se sabe. */
    public UUID entidadDelDato() {
        return entidadDelDato;
    }
}

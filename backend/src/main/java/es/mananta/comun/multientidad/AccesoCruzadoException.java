package es.mananta.comun.multientidad;

/**
 * Intento de leer o escribir un dato de una entidad distinta de la activa. Se responde {@code 404},
 * igual que un recurso inexistente, y se registra en el log de seguridad.
 */
public class AccesoCruzadoException extends RuntimeException {

    public AccesoCruzadoException(String mensaje) {
        super(mensaje);
    }
}

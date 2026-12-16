package es.mananta.calendario.api;

import java.util.UUID;

/**
 * Otro módulo que usa los actos propios (S24). Si alguno dice que un acto está en uso, no se puede borrar
 * ({@code 409 en_uso}). Así el calendario no depende de quien usa sus actos.
 */
public interface UsoTiposActo {

    /** ¿Usa el módulo este acto de la entidad activa? */
    boolean enUso(UUID tipoActoId);
}

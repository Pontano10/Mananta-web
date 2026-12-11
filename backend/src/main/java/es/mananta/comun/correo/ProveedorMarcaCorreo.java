package es.mananta.comun.correo;

import java.util.UUID;

/**
 * Da la {@link MarcaCorreo} de una entidad. Lo implementa el módulo {@code entidad}: así {@code comun}
 * no depende de ningún módulo de dominio.
 */
public interface ProveedorMarcaCorreo {

    MarcaCorreo marcaDe(UUID entidadId);
}

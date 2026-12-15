package es.mananta.censo.api;

import java.util.UUID;

/**
 * Categoría de cuota de la entidad (S17).
 *
 * @param activa     si se puede asignar a fichas nuevas o cambiadas
 * @param porDefecto la que se propone en las altas (siempre hay una, y está activa)
 * @param hermanos   fichas que la tienen asignada (las de baja incluidas)
 */
public record CategoriaCuotaResumen(UUID id, String nombre, boolean activa, boolean porDefecto, long hermanos) {
}

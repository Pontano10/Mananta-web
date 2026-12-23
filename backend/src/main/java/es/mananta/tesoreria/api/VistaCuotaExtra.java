package es.mananta.tesoreria.api;

import java.util.List;
import java.util.UUID;

/**
 * Detalle de una cuota extraordinaria. {@code hermanos} lista la selección o, emitida, los asignados.
 * {@code asistencia} solo viene en las de alcance {@code ASISTENTES} (S49).
 */
public record VistaCuotaExtra(ResumenCuotaExtra cuota, String descripcion, List<UUID> categorias,
        List<HermanoCuotaExtra> hermanos, long version, AsistenciaCuotaExtra asistencia) {
}

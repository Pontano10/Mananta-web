package es.mananta.tesoreria.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/** Hermanos que se añaden a una cuota extraordinaria ya emitida. */
public record DatosHermanosCuotaExtra(@NotEmpty @Size(max = 5000) List<UUID> hermanos) {
}

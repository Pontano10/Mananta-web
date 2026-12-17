package es.mananta.tesoreria.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/**
 * Recibos devueltos que vuelven a pendientes para entrar en la próxima remesa (S31). {@code confirmado}: quien lo
 * pide ha revisado la cuenta o el mandato cuando el banco dijo que no servían.
 */
public record DatosVolverARemesar(@NotEmpty @Size(max = 500) List<UUID> recibos, Boolean confirmado) {
}

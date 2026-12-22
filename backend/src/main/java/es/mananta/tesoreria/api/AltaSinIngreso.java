package es.mananta.tesoreria.api;

import java.time.LocalDate;
import java.util.UUID;

/** Hermano dado de alta hace poco al que no se le ha cobrado la cuota de ingreso (S50). */
public record AltaSinIngreso(UUID id, int numero, String nombre, LocalDate fechaAlta) {
}

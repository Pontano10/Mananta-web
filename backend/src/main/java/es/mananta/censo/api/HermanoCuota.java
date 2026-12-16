package es.mananta.censo.api;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Lo que Tesorería necesita de una ficha para calcular su cuota (S27), sin datos sensibles.
 *
 * @param pagadorId           su pagador, o {@code null} si se paga a sí mismo
 * @param pagadorConMandato   si quien paga (el pagador, o él mismo) tiene un mandato SEPA vigente
 */
public record HermanoCuota(UUID id, int numero, String nombre, String apellido1, String apellido2,
        EstadoHermano estado, LocalDate fechaAlta, UUID categoriaId, UUID pagadorId, boolean pagadorConMandato) {

    public String nombreCompleto() {
        return (nombre + " " + apellido1 + (apellido2 == null || apellido2.isBlank() ? "" : " " + apellido2)).trim();
    }
}

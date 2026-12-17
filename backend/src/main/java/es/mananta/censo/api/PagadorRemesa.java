package es.mananta.censo.api;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Lo que una remesa SEPA (S30) necesita de un pagador. El IBAN va completo y descifrado: solo para el generador
 * del fichero y para guardarlo cifrado; nunca se devuelve al navegador ni se escribe en logs.
 *
 * @param mandato nulo si no tiene mandato vigente
 */
public record PagadorRemesa(UUID id, int numero, String titular, String iban, MandatoRemesa mandato,
        boolean mandatoCaducado, boolean cuentaCambiada) {

    @Override
    public String toString() {
        return "PagadorRemesa[" + id + "]";
    }

    /** Mandato vigente del pagador. {@code cobrado} si ya tiene algún adeudo cobrado. */
    public record MandatoRemesa(UUID id, String referencia, LocalDate fechaFirma, boolean cobrado) {
    }
}

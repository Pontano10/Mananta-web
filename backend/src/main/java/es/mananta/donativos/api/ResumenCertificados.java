package es.mananta.donativos.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Donantes con donativos vigentes en un año natural, por nombre, con su número y total. */
public record ResumenCertificados(int anio, boolean configurada, List<Fila> donantes, BigDecimal total) {

    /** Un donante del año. NIF enmascarado. */
    public record Fila(UUID donanteId, String nombre, String nif, long donativos, BigDecimal total) {
    }
}

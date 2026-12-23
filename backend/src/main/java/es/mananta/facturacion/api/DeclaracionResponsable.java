package es.mananta.facturacion.api;

import java.time.LocalDate;

/** Declaración responsable del sistema de facturación (Orden HAC/1177/2024, art. 15), con los datos del productor. */
public record DeclaracionResponsable(String sistema, String idSistema, String version, String productor, String nif,
        String direccion, LocalDate fecha, String lugar) {
}

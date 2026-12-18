package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Proveedor para Tesorería. El IBAN va siempre enmascarado; NIF y teléfono, completos (los necesita quien paga).
 * {@code pendientes} y {@code importePendiente}: sus facturas sin pagar.
 */
public record ProveedorVista(UUID id, String nombre, String nif, String correo, String telefono, String ibanEnmascarado,
        UUID categoriaId, String categoria, String nota, boolean archivado, long pendientes, BigDecimal importePendiente,
        long version) {
}

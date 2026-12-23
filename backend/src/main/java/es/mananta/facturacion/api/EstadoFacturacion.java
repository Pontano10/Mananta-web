package es.mananta.facturacion.api;

import java.time.Instant;

/**
 * Estado del envío a Hacienda (S43). {@code incidencia}: por qué no se está pudiendo enviar; mientras dure, se avisa de
 * cuántos registros esperan. {@code datosCompletos}: la entidad tiene CIF y dirección, sin los que no puede facturar.
 */
public record EstadoFacturacion(boolean pruebas, boolean datosCompletos, long pendientes, long rechazados,
        Instant ultimoEnvio, String incidencia) {
}

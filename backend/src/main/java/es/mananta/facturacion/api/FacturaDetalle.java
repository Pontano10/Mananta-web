package es.mananta.facturacion.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Factura emitida (S43). El NIF del destinatario va enmascarado y sin domicilio para quien solo tiene {@code VER}. */
public record FacturaDetalle(UUID id, String numero, TipoFactura tipo, LocalDate fecha, LocalDate fechaOperacion,
        Destinatario destinatario, List<Linea> lineas, List<Desglose> desglose, BigDecimal base, BigDecimal cuota,
        BigDecimal total, Referencia rectifica, String motivoRectificacion, List<Referencia> rectificativas,
        EstadoFactura estado, String motivoAnulacion, Instant anulada, EstadoEnvioFactura envio, List<Registro> registros,
        boolean sePuedeRectificar, boolean sePuedeAnular, boolean sePuedeReenviar) {

    public record Destinatario(String nombre, String nif, String domicilio) {
    }

    public record Linea(String descripcion, BigDecimal base, TratamientoIva tratamiento) {
    }

    public record Desglose(TratamientoIva tratamiento, BigDecimal base, BigDecimal cuota) {
    }

    public record Referencia(UUID id, String numero) {
    }

    /** Un registro enviado (o por enviar) a Hacienda. */
    public record Registro(boolean anulacion, Instant momento, EstadoEnvioFactura estado, String codigoError,
            String error, String csv) {
    }
}

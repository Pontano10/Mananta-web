package es.mananta.facturacion;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Huella de los registros de facturación (S43), según «Detalle de las especificaciones técnicas para generación de la
 * huella o hash» de la AEAT: SHA-256 de los campos en este orden, en hexadecimal y mayúsculas. Los importes y las
 * fechas son los mismos textos que van en el XML.
 */
final class HuellaRegistro {

    private HuellaRegistro() {
    }

    static String alta(String nif, String numero, String fecha, String tipo, String cuota, String importe,
            String anterior, String momento) {
        return sha256("IDEmisorFactura=" + nif + "&NumSerieFactura=" + numero + "&FechaExpedicionFactura=" + fecha
                + "&TipoFactura=" + tipo + "&CuotaTotal=" + cuota + "&ImporteTotal=" + importe + "&Huella="
                + (anterior == null ? "" : anterior) + "&FechaHoraHusoGenRegistro=" + momento);
    }

    static String anulacion(String nif, String numero, String fecha, String anterior, String momento) {
        return sha256("IDEmisorFacturaAnulada=" + nif + "&NumSerieFacturaAnulada=" + numero
                + "&FechaExpedicionFacturaAnulada=" + fecha + "&Huella=" + (anterior == null ? "" : anterior)
                + "&FechaHoraHusoGenRegistro=" + momento);
    }

    private static String sha256(String texto) {
        try {
            byte[] resumen = MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().withUpperCase().formatHex(resumen);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

package es.mananta.facturacion;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;

import es.mananta.facturacion.api.FacturaDetalle.Desglose;
import es.mananta.facturacion.api.TipoFactura;

/**
 * XML de los registros de facturación y del envío (S43), con los esquemas {@code SuministroInformacion.xsd} y
 * {@code SuministroLR.xsd} de la AEAT. El orden de los elementos es el del esquema. El texto de cada registro se guarda
 * tal cual al generarlo y se envía sin rehacerlo.
 */
final class RegistroXml {

    static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    static final String BASE = "https://www2.agenciatributaria.gob.es/static_files/common/internet/dep/aplicaciones/es/"
            + "aeat/tike/cont/ws/";
    static final String SF = BASE + "SuministroInformacion.xsd";
    static final String LR = BASE + "SuministroLR.xsd";
    static final int MAX_DESCRIPCION = 500;
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final DateTimeFormatter MOMENTO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx");

    private RegistroXml() {
    }

    /** Identificación de una factura. */
    record IdFactura(String nif, String numero, LocalDate fecha) {
    }

    /** Registro anterior de la cadena; nulo si es el primero. */
    record Anterior(IdFactura factura, String huella) {
    }

    /** Sistema informático que genera el registro. */
    record Sistema(String productor, String nif, String id, String version, String instalacion) {
    }

    /**
     * Datos de un alta. {@code rechazoPrevio}: {@code X} si Hacienda nunca llegó a aceptar la factura, {@code S} si
     * aceptó una versión y rechazó la última, nulo si no procede. {@code rectifica}, solo en rectificativas.
     */
    record Alta(IdFactura id, String emisor, boolean subsanacion, String rechazoPrevio, TipoFactura tipo,
            IdFactura rectifica, LocalDate fechaOperacion, String descripcion, String destinatario,
            String nifDestinatario, List<Desglose> desglose, BigDecimal cuota, BigDecimal total) {
    }

    /** Datos de una anulación. {@code sinRegistroPrevio}: Hacienda no tiene el alta. */
    record Anulacion(IdFactura id, boolean sinRegistroPrevio, boolean rechazoPrevio) {
    }

    /** Registro generado: su huella y su XML. */
    record Registro(String huella, String xml) {
    }

    static Registro alta(Alta a, Anterior anterior, Sistema sistema, Instant momento) {
        String cuota = importe(a.cuota());
        String total = importe(a.total());
        String hora = momento(momento);
        String huella = HuellaRegistro.alta(a.id().nif(), a.id().numero(), fecha(a.id().fecha()), a.tipo().name(), cuota,
                total, anterior == null ? null : anterior.huella(), hora);
        StringBuilder x = new StringBuilder(2500).append("<sf:RegistroAlta xmlns:sf=\"").append(SF).append("\">");
        dato(x, "IDVersion", "1.0");
        x.append("<sf:IDFactura>");
        id(x, a.id(), "");
        x.append("</sf:IDFactura>");
        dato(x, "NombreRazonEmisor", a.emisor());
        if (a.subsanacion()) {
            dato(x, "Subsanacion", "S");
        }
        dato(x, "RechazoPrevio", a.rechazoPrevio());
        dato(x, "TipoFactura", a.tipo().name());
        if (a.rectifica() != null) {
            dato(x, "TipoRectificativa", "I");
            x.append("<sf:FacturasRectificadas><sf:IDFacturaRectificada>");
            id(x, a.rectifica(), "");
            x.append("</sf:IDFacturaRectificada></sf:FacturasRectificadas>");
        }
        if (a.fechaOperacion() != null) {
            dato(x, "FechaOperacion", fecha(a.fechaOperacion()));
        }
        dato(x, "DescripcionOperacion", recortar(a.descripcion(), MAX_DESCRIPCION));
        if (a.tipo().simplificada()) {
            dato(x, "FacturaSinIdentifDestinatarioArt61d", "S");
        } else {
            x.append("<sf:Destinatarios><sf:IDDestinatario>");
            dato(x, "NombreRazon", a.destinatario());
            dato(x, "NIF", a.nifDestinatario());
            x.append("</sf:IDDestinatario></sf:Destinatarios>");
        }
        x.append("<sf:Desglose>");
        for (Desglose d : a.desglose()) {
            x.append("<sf:DetalleDesglose>");
            dato(x, "Impuesto", "01");
            dato(x, "ClaveRegimen", "01");
            if (d.tratamiento().exenta()) {
                dato(x, "OperacionExenta", "E1");
                dato(x, "BaseImponibleOimporteNoSujeto", importe(d.base()));
            } else {
                dato(x, "CalificacionOperacion", "S1");
                dato(x, "TipoImpositivo", importe(d.tratamiento().tipo()));
                dato(x, "BaseImponibleOimporteNoSujeto", importe(d.base()));
                dato(x, "CuotaRepercutida", importe(d.cuota()));
            }
            x.append("</sf:DetalleDesglose>");
        }
        x.append("</sf:Desglose>");
        dato(x, "CuotaTotal", cuota);
        dato(x, "ImporteTotal", total);
        cierre(x, anterior, sistema, hora, huella);
        return new Registro(huella, x.append("</sf:RegistroAlta>").toString());
    }

    static Registro anulacion(Anulacion a, Anterior anterior, Sistema sistema, Instant momento) {
        String hora = momento(momento);
        String huella = HuellaRegistro.anulacion(a.id().nif(), a.id().numero(), fecha(a.id().fecha()),
                anterior == null ? null : anterior.huella(), hora);
        StringBuilder x = new StringBuilder(1500).append("<sf:RegistroAnulacion xmlns:sf=\"").append(SF).append("\">");
        dato(x, "IDVersion", "1.0");
        x.append("<sf:IDFactura>");
        id(x, a.id(), "Anulada");
        x.append("</sf:IDFactura>");
        if (a.sinRegistroPrevio()) {
            dato(x, "SinRegistroPrevio", "S");
        }
        if (a.rechazoPrevio()) {
            dato(x, "RechazoPrevio", "S");
        }
        cierre(x, anterior, sistema, hora, huella);
        return new Registro(huella, x.append("</sf:RegistroAnulacion>").toString());
    }

    /** Mensaje SOAP con los registros, en orden. {@code incidencia}: se envían tarde por un fallo de comunicación. */
    static String envio(String nif, String nombre, boolean incidencia, List<String> registros) {
        StringBuilder x = new StringBuilder(1000 + registros.size() * 2500)
                .append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
                .append("<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:sfLR=\"")
                .append(LR).append("\" xmlns:sf=\"").append(SF)
                .append("\"><soapenv:Body><sfLR:RegFactuSistemaFacturacion><sfLR:Cabecera><sf:ObligadoEmision>");
        dato(x, "NombreRazon", nombre);
        dato(x, "NIF", nif);
        x.append("</sf:ObligadoEmision>");
        if (incidencia) {
            x.append("<sf:RemisionVoluntaria><sf:Incidencia>S</sf:Incidencia></sf:RemisionVoluntaria>");
        }
        x.append("</sfLR:Cabecera>");
        registros.forEach(r -> x.append("<sfLR:RegistroFactura>").append(r).append("</sfLR:RegistroFactura>"));
        return x.append("</sfLR:RegFactuSistemaFacturacion></soapenv:Body></soapenv:Envelope>").toString();
    }

    private static void id(StringBuilder x, IdFactura f, String sufijo) {
        dato(x, "IDEmisorFactura" + sufijo, f.nif());
        dato(x, "NumSerieFactura" + sufijo, f.numero());
        dato(x, "FechaExpedicionFactura" + sufijo, fecha(f.fecha()));
    }

    private static void cierre(StringBuilder x, Anterior anterior, Sistema s, String hora, String huella) {
        x.append("<sf:Encadenamiento>");
        if (anterior == null) {
            dato(x, "PrimerRegistro", "S");
        } else {
            x.append("<sf:RegistroAnterior>");
            id(x, anterior.factura(), "");
            dato(x, "Huella", anterior.huella());
            x.append("</sf:RegistroAnterior>");
        }
        x.append("</sf:Encadenamiento><sf:SistemaInformatico>");
        dato(x, "NombreRazon", s.productor());
        dato(x, "NIF", s.nif());
        dato(x, "NombreSistemaInformatico", PropiedadesFacturacion.NOMBRE_SISTEMA);
        dato(x, "IdSistemaInformatico", s.id());
        dato(x, "Version", s.version());
        dato(x, "NumeroInstalacion", s.instalacion());
        dato(x, "TipoUsoPosibleSoloVerifactu", "S");
        dato(x, "TipoUsoPosibleMultiOT", "S");
        // Cada entidad ve una sola facturación (la suya), aunque el sistema sirva a varias.
        dato(x, "IndicadorMultiplesOT", "N");
        x.append("</sf:SistemaInformatico>");
        dato(x, "FechaHoraHusoGenRegistro", hora);
        dato(x, "TipoHuella", "01");
        dato(x, "Huella", huella);
    }

    static String importe(BigDecimal valor) {
        return valor.setScale(2).toPlainString();
    }

    static String fecha(LocalDate fecha) {
        return FECHA.format(fecha);
    }

    static String momento(Instant momento) {
        return MOMENTO.format(momento.truncatedTo(ChronoUnit.SECONDS).atZone(MADRID));
    }

    static String recortar(String texto, int maximo) {
        if (texto.length() <= maximo) {
            return texto;
        }
        // Sin partir un par suplente (emoji) por la mitad.
        int fin = Character.isHighSurrogate(texto.charAt(maximo - 1)) ? maximo - 1 : maximo;
        return texto.substring(0, fin).strip();
    }

    private static void dato(StringBuilder x, String nombre, String valor) {
        if (valor == null) {
            return;
        }
        x.append("<sf:").append(nombre).append('>');
        valor.codePoints().forEach(c -> {
            switch (c) {
                case '&' -> x.append("&amp;");
                case '<' -> x.append("&lt;");
                case '>' -> x.append("&gt;");
                default -> {
                    boolean admitido = c >= 0x20 && c != 0xFFFE && c != 0xFFFF && !(c >= 0xD800 && c <= 0xDFFF);
                    x.appendCodePoint(admitido ? c : ' ');
                }
            }
        });
        x.append("</sf:").append(nombre).append('>');
    }
}

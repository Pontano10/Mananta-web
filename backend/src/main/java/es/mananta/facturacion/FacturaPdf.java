package es.mananta.facturacion;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.MessageFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import es.mananta.comun.pdf.DocumentoPdf;
import es.mananta.facturacion.PropiedadesFacturacion.Entorno;
import es.mananta.facturacion.api.EstadoFactura;
import es.mananta.facturacion.api.FacturaDetalle;

/**
 * Factura en PDF (S43) con el contenido del RD 1619/2012 y el QR tributario de la Orden HAC/1177/2024: arriba de la
 * primera página, entre 30 y 40 mm, corrección M y con sus textos. Las de ensayo salen con la marca «PRUEBA».
 */
final class FacturaPdf {

    private static final Locale ES = Locale.forLanguageTag("es");
    private static final ResourceBundle TEXTOS = ResourceBundle.getBundle("i18n.facturacion", ES);
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy", ES);
    private static final float LADO_QR_MM = 35;

    private FacturaPdf() {
    }

    /** Dirección de cotejo de la AEAT que lleva el QR. */
    static String urlCotejo(Entorno entorno, String nif, String numero, LocalDate fecha, BigDecimal total) {
        return entorno.urlCotejo() + "?nif=" + codificar(nif) + "&numserie=" + codificar(numero) + "&fecha="
                + RegistroXml.fecha(fecha) + "&importe=" + RegistroXml.importe(total);
    }

    private static String codificar(String valor) {
        return URLEncoder.encode(valor, StandardCharsets.UTF_8).replace("+", "%20");
    }

    static boolean[][] modulos(String contenido) {
        try {
            BitMatrix m = new QRCodeWriter().encode(contenido, BarcodeFormat.QR_CODE, 0, 0,
                    Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 0));
            boolean[][] modulos = new boolean[m.getHeight()][m.getWidth()];
            for (int fila = 0; fila < m.getHeight(); fila++) {
                for (int columna = 0; columna < m.getWidth(); columna++) {
                    modulos[fila][columna] = m.get(columna, fila);
                }
            }
            return modulos;
        } catch (WriterException e) {
            throw new IllegalStateException("No se pudo generar el código QR", e);
        }
    }

    static byte[] generar(FacturasService.Factura f, String nif, String domicilio, List<FacturaDetalle.Linea> lineas,
            String rectifica, byte[] logo, Entorno entorno) {
        List<DocumentoPdf.Bloque> bloques = new ArrayList<>();
        List<DocumentoPdf.Dato> datos = new ArrayList<>();
        datos.add(dato("dato.fecha", FECHA.format(f.fecha())));
        if (f.fechaOperacion() != null) {
            datos.add(dato("dato.fecha_operacion", FECHA.format(f.fechaOperacion())));
        }
        if (rectifica != null) {
            datos.add(dato("dato.rectifica", rectifica));
            datos.add(dato("dato.motivo", f.motivoRectificacion()));
        }
        bloques.add(new DocumentoPdf.Datos(datos));
        if (f.destinatario() != null) {
            bloques.add(new DocumentoPdf.Seccion(texto("seccion.destinatario")));
            bloques.add(new DocumentoPdf.Datos(List.of(dato("dato.nombre", f.destinatario()), dato("dato.nif", nif),
                    dato("dato.domicilio", domicilio))));
        }
        bloques.add(new DocumentoPdf.Seccion(texto("seccion.conceptos")));
        for (FacturaDetalle.Linea l : lineas) {
            bloques.add(new DocumentoPdf.Texto(texto("linea", l.descripcion(), importe(l.base()),
                    texto("tratamiento." + l.tratamiento()))));
        }
        bloques.add(new DocumentoPdf.Seccion(texto("seccion.importes")));
        List<DocumentoPdf.Dato> importes = new ArrayList<>();
        boolean exenta = false;
        for (FacturaDetalle.Desglose d : CalculoFactura.de(lineas).desglose()) {
            String tratamiento = texto("tratamiento." + d.tratamiento());
            importes.add(new DocumentoPdf.Dato(texto("dato.base", tratamiento), euros(d.base())));
            if (d.tratamiento().exenta()) {
                exenta = true;
            } else {
                importes.add(new DocumentoPdf.Dato(texto("dato.cuota", tratamiento), euros(d.cuota())));
            }
        }
        importes.add(dato("dato.total", euros(f.total())));
        bloques.add(new DocumentoPdf.Datos(importes));
        if (exenta) {
            bloques.add(new DocumentoPdf.Texto(texto("exencion")));
        }
        String marca = f.estado() == EstadoFactura.ANULADA ? texto("marca.anulada")
                : entorno == Entorno.PRUEBAS ? texto("marca.pruebas") : null;
        DocumentoPdf.CodigoQr qr = new DocumentoPdf.CodigoQr(texto("qr.encima"),
                modulos(urlCotejo(entorno, f.emisorNif(), f.numero(), f.fecha(), f.total())), LADO_QR_MM,
                texto("qr.debajo"));
        return DocumentoPdf.generar(new DocumentoPdf.Documento(new DocumentoPdf.Membrete(f.emisorNombre(),
                texto("membrete.detalle", f.emisorNif(), f.emisorDomicilio()), logo),
                texto("titulo." + f.tipo(), f.numero()), marca, bloques, texto("pie", f.emisorNombre(), f.numero()),
                texto("pagina"), qr));
    }

    private static DocumentoPdf.Dato dato(String clave, String valor) {
        return new DocumentoPdf.Dato(texto(clave), valor);
    }

    private static String texto(String clave, Object... argumentos) {
        String patron = TEXTOS.getString(clave);
        return argumentos.length == 0 ? patron : new MessageFormat(patron, ES).format(argumentos);
    }

    private static String euros(BigDecimal importe) {
        return texto("importe", importe(importe));
    }

    private static String importe(BigDecimal importe) {
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(ES)).format(importe);
    }
}

package es.mananta.facturacion;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

import es.mananta.facturacion.api.EstadoEnvioFactura;

/**
 * Respuesta de la AEAT a un envío ({@code RespuestaSuministro.xsd}, S43). {@code espera}: segundos que hay que dejar
 * pasar antes del siguiente envío.
 */
record RespuestaAeat(String csv, int espera, List<Linea> lineas) {

    static final int ESPERA_POR_DEFECTO = 60;
    static final int ESPERA_MAXIMA = 3600;
    private static final String RESPUESTA = RegistroXml.BASE + "RespuestaSuministro.xsd";
    private static final int MAX_ERROR = 1500;

    /** Resultado de un registro. {@code duplicado}: lo que Hacienda ya tenía, si lo rechaza por repetido. */
    record Linea(String numero, boolean anulacion, EstadoEnvioFactura estado, String codigo, String error,
            String duplicado) {
    }

    /** La AEAT no ha procesado el envío (fallo SOAP o respuesta que no se entiende). */
    static final class EnvioNoProcesado extends Exception {
        EnvioNoProcesado(String mensaje) {
            super(mensaje);
        }
    }

    static RespuestaAeat leer(byte[] cuerpo) throws EnvioNoProcesado {
        Element raiz;
        try {
            raiz = analizador().parse(new ByteArrayInputStream(cuerpo)).getDocumentElement();
        } catch (SAXException | IOException e) {
            throw new EnvioNoProcesado("La respuesta de Hacienda no se entiende.");
        }
        Node fallo = raiz.getElementsByTagNameNS("*", "faultstring").item(0);
        if (fallo != null) {
            throw new EnvioNoProcesado("Hacienda ha rechazado el envío: " + limpiar(fallo.getTextContent(), 400));
        }
        Element r = (Element) raiz.getElementsByTagNameNS(RESPUESTA, "RespuestaRegFactuSistemaFacturacion").item(0);
        if (r == null) {
            throw new EnvioNoProcesado("La respuesta de Hacienda no se entiende.");
        }
        List<Linea> lineas = new ArrayList<>();
        for (Element l : hijos(r, "RespuestaLinea")) {
            Element duplicado = hijo(l, "RegistroDuplicado");
            EstadoEnvioFactura estado = switch (String.valueOf(texto(l, "EstadoRegistro"))) {
                case "Correcto" -> EstadoEnvioFactura.ACEPTADO;
                case "AceptadoConErrores" -> EstadoEnvioFactura.ACEPTADO_CON_ERRORES;
                case "Incorrecto" -> EstadoEnvioFactura.RECHAZADO;
                default -> throw new EnvioNoProcesado("La respuesta de Hacienda no se entiende.");
            };
            lineas.add(new Linea(texto(hijo(l, "IDFactura"), "NumSerieFactura"),
                    "Anulacion".equals(texto(hijo(l, "Operacion"), "TipoOperacion")), estado,
                    recortado(texto(l, "CodigoErrorRegistro"), 20), limpiar(texto(l, "DescripcionErrorRegistro"), MAX_ERROR),
                    duplicado == null ? null : texto(duplicado, "EstadoRegistroDuplicado")));
        }
        return new RespuestaAeat(recortado(texto(r, "CSV"), 100), espera(texto(r, "TiempoEsperaEnvio")), lineas);
    }

    private static int espera(String valor) {
        return valor != null && valor.matches("\\d{1,6}")
                ? Math.clamp(Integer.parseInt(valor), 1, ESPERA_MAXIMA) : ESPERA_POR_DEFECTO;
    }

    /** Los textos de error pueden repetir el NIF del destinatario: se tapa antes de guardarlos. */
    static String limpiar(String texto, int maximo) {
        return texto == null ? null
                : recortado(texto.strip().replaceAll("(?i)\\b(?:[0-9]{8}[A-Z]|[A-Z][0-9]{7}[0-9A-Z])\\b", "***"), maximo);
    }

    private static String recortado(String texto, int maximo) {
        return texto == null || texto.isBlank() ? null : RegistroXml.recortar(texto.strip(), maximo);
    }

    private static List<Element> hijos(Element padre, String nombre) {
        List<Element> hijos = new ArrayList<>();
        for (Node n = padre == null ? null : padre.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && nombre.equals(e.getLocalName())) {
                hijos.add(e);
            }
        }
        return hijos;
    }

    private static Element hijo(Element padre, String nombre) {
        List<Element> hijos = hijos(padre, nombre);
        return hijos.isEmpty() ? null : hijos.getFirst();
    }

    private static String texto(Element padre, String nombre) {
        Element e = hijo(padre, nombre);
        return e == null ? null : e.getTextContent().strip();
    }

    private static DocumentBuilder analizador() {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            DocumentBuilder b = f.newDocumentBuilder();
            b.setErrorHandler(null);
            return b;
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
    }
}

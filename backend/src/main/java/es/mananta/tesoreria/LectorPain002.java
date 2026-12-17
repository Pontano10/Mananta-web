package es.mananta.tesoreria;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;

/**
 * Lee el informe de estado de adeudos que el banco devuelve al acreedor (ISO 20022 pain.002, S31): rechazos y
 * devoluciones de una remesa pain.008. Admite {@code pain.002.001.03} (la que siguen entregando la mayoría de bancos
 * españoles, guía AEB) y {@code pain.002.001.10} (la pareja de {@code pain.008.001.08}); ambas comparten los campos
 * que se usan aquí. Puro: no toca la base de datos. El analizador no admite DTD ni entidades externas.
 */
final class LectorPain002 {

    static final int TAMANO_MAXIMO = 5 * 1024 * 1024;
    static final int MAX_TRANSACCIONES = 5000;
    static final String MOTIVO_SIN_ESPECIFICAR = "MS03";
    private static final String PREFIJO = "urn:iso:std:iso:20022:tech:xsd:";
    private static final Set<String> VERSIONES = Set.of("pain.002.001.03", "pain.002.001.10");
    private static final Pattern CODIGO = Pattern.compile("^[A-Z0-9]{4}$");
    private static final Pattern IMPORTE = Pattern.compile("^\\d{1,10}(\\.\\d{1,2})?$");
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private LectorPain002() {
    }

    /** Lo que dice el fichero, sin cruzarlo todavía con las remesas. */
    record Informe(String formato, String msgIdOriginal, LocalDate fecha, boolean grupoRechazado,
            String motivoGrupo, List<Transaccion> rechazadas, int otras) {
    }

    /**
     * Un adeudo rechazado o devuelto. {@code importe} y {@code msgIdOriginal} pueden faltar en el fichero: el
     * importe se comprueba solo si viene; el mensaje original es el del grupo.
     */
    record Transaccion(String msgIdOriginal, String endToEndId, String motivo, BigDecimal importe) {
    }

    static Informe leer(byte[] contenido) {
        if (contenido == null || contenido.length == 0) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO, "El fichero está vacío.");
        }
        if (contenido.length > TAMANO_MAXIMO) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_DEMASIADO_GRANDE, "El fichero no puede pasar de 5 MB.");
        }
        Document documento = analizar(contenido);
        Element raiz = documento.getDocumentElement();
        String espacio = raiz.getNamespaceURI();
        String version = espacio != null && espacio.startsWith(PREFIJO) ? espacio.substring(PREFIJO.length()) : "";
        if (!"Document".equals(raiz.getLocalName()) || !VERSIONES.contains(version)) {
            throw new ExcepcionNegocio(CodigoError.FORMATO_NO_ADMITIDO);
        }
        Element informe = hijo(raiz, "CstmrPmtStsRpt");
        Element grupo = informe == null ? null : hijo(informe, "OrgnlGrpInfAndSts");
        if (grupo == null) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO,
                    "El fichero no es un informe de estado de adeudos (pain.002) completo.");
        }
        Element cabecera = hijo(informe, "GrpHdr");
        LocalDate fecha = fecha(cabecera == null ? null : texto(cabecera, "CreDtTm"));
        String msgId = texto(grupo, "OrgnlMsgId");
        String estadoGrupo = texto(grupo, "GrpSts");
        List<Transaccion> rechazadas = new ArrayList<>();
        int otras = 0;
        int total = 0;
        for (Element bloque : hijos(informe, "OrgnlPmtInfAndSts")) {
            String estadoBloque = texto(bloque, "PmtInfSts");
            for (Element tx : hijos(bloque, "TxInfAndSts")) {
                if (++total > MAX_TRANSACCIONES) {
                    throw new ExcepcionNegocio(CodigoError.DEMASIADAS_FILAS,
                            "El fichero tiene más de 5.000 operaciones. Pide al banco ficheros más pequeños.");
                }
                // Sin estado propio, solo se hereda el rechazo del bloque o del grupo (un «PART» no dice nada).
                String estado = texto(tx, "TxSts");
                if (estado == null && ("RJCT".equals(estadoBloque) || "RJCT".equals(estadoGrupo))) {
                    estado = "RJCT";
                }
                String motivo = motivo(tx);
                if (motivo == null && ("RJCT".equals(estadoBloque) || "RJCT".equals(estadoGrupo))) {
                    // El motivo del bloque solo vale para sus operaciones si el bloque (o el grupo) se rechazó entero.
                    motivo = motivo(bloque);
                }
                boolean rechazada = "RJCT".equals(estado) || (estado == null && motivo != null);
                if (!rechazada) {
                    otras++;
                    continue;
                }
                String e2e = texto(tx, "OrgnlEndToEndId");
                Element referencia = hijo(tx, "OrgnlTxRef");
                rechazadas.add(new Transaccion(msgId, e2e == null ? "" : e2e,
                        motivo == null ? MOTIVO_SIN_ESPECIFICAR : motivo, importe(referencia)));
            }
        }
        boolean grupoRechazado = "RJCT".equals(estadoGrupo) && rechazadas.isEmpty();
        return new Informe(version, msgId == null ? "" : msgId, fecha, grupoRechazado,
                grupoRechazado ? primero(motivo(grupo), MOTIVO_SIN_ESPECIFICAR) : null, rechazadas, otras);
    }

    private static Document analizar(byte[] contenido) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            DocumentBuilder b = f.newDocumentBuilder();
            b.setErrorHandler(null);
            return b.parse(new ByteArrayInputStream(contenido));
        } catch (SAXException | IOException e) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO,
                    "El fichero no es un XML válido. Descarga de nuevo el fichero de devoluciones del banco.");
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Código de motivo ({@code StsRsnInf/Rsn/Cd}, o {@code Prtry} si tiene forma de código). */
    private static String motivo(Element padre) {
        for (Element info : hijos(padre, "StsRsnInf")) {
            Element rsn = hijo(info, "Rsn");
            if (rsn == null) {
                continue;
            }
            String codigo = primero(texto(rsn, "Cd"), texto(rsn, "Prtry"));
            if (codigo != null) {
                String c = codigo.strip().toUpperCase(Locale.ROOT);
                if (CODIGO.matcher(c).matches()) {
                    return c;
                }
            }
        }
        return null;
    }

    private static BigDecimal importe(Element referencia) {
        if (referencia == null) {
            return null;
        }
        Element amt = hijo(referencia, "Amt");
        String valor = amt == null ? null : texto(amt, "InstdAmt");
        if (valor == null) {
            return null;
        }
        String limpio = valor.strip();
        // Solo «123» o «123.45»: sin exponentes (un «1E+600000000» costaría minutos de CPU y cientos de MB).
        if (!IMPORTE.matcher(limpio).matches()) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO, "Hay un importe que no se puede leer.");
        }
        try {
            return new BigDecimal(limpio).setScale(2);
        } catch (NumberFormatException | ArithmeticException e) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO, "Hay un importe que no se puede leer.");
        }
    }

    /** Día en Madrid de {@code CreDtTm}: con zona se convierte; sin zona se toma la fecha tal cual. */
    static LocalDate fecha(String valor) {
        if (valor == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(valor).atZoneSameInstant(MADRID).toLocalDate();
        } catch (DateTimeParseException e) {
            try {
                return LocalDate.parse(valor.substring(0, Math.min(10, valor.length())));
            } catch (DateTimeParseException e2) {
                return null;
            }
        }
    }

    private static String primero(String... valores) {
        for (String v : valores) {
            if (v != null && !v.isBlank()) {
                return v.strip();
            }
        }
        return null;
    }

    private static Element hijo(Element padre, String nombre) {
        for (Node n = padre.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && nombre.equals(e.getLocalName())) {
                return e;
            }
        }
        return null;
    }

    private static List<Element> hijos(Element padre, String nombre) {
        List<Element> lista = new ArrayList<>();
        for (Node n = padre.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && nombre.equals(e.getLocalName())) {
                lista.add(e);
            }
        }
        return lista;
    }

    private static String texto(Element padre, String nombre) {
        Element e = hijo(padre, nombre);
        if (e == null) {
            return null;
        }
        String t = e.getTextContent();
        return t == null || t.isBlank() ? null : t.strip();
    }
}

package es.mananta.tesoreria;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import javax.xml.XMLConstants;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import javax.xml.validation.Validator;

import org.xml.sax.SAXException;

import es.mananta.comun.sepa.CaracteresSepa;
import es.mananta.tesoreria.api.SecuenciaAdeudo;

/**
 * Genera el fichero de adeudos SEPA esquema básico (CORE) en formato ISO 20022 {@code pain.008.001.08}, según las
 * guías de implementación cliente-banco del EPC (EPC130-08) y el folleto de la AEB (octubre 2025), y lo valida
 * contra el XSD oficial (S30). No accede a datos: recibe todo hecho, para reutilizarlo en la remesa de Mananta (S39).
 * Un bloque {@code PmtInf} por secuencia; sin BIC (IBAN-only) y sin direcciones (cuentas del EEE).
 */
final class GeneradorPain008 {

    static final String ESPACIO_NOMBRES = "urn:iso:std:iso:20022:tech:xsd:pain.008.001.08";
    private static final String XSD = "/sepa/pain.008.001.08.xsd";
    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final Schema ESQUEMA = cargarEsquema();

    /** Datos comunes del fichero. {@code acreedorId} es el identificador de acreedor SEPA (AT-02). */
    record Cabecera(String msgId, LocalDateTime creado, String acreedorNombre, String acreedorIban,
            String acreedorId, LocalDate fechaCobro, String prefijoBloque) {
    }

    /** Un adeudo. Los textos se adaptan aquí al juego de caracteres SEPA. */
    record Adeudo(String endToEndId, BigDecimal importe, String mandatoReferencia, LocalDate mandatoFechaFirma,
            String deudorNombre, String deudorIban, String concepto, SecuenciaAdeudo secuencia) {

        @Override
        public String toString() {
            return "Adeudo[" + endToEndId + "]";
        }
    }

    private GeneradorPain008() {
    }

    /** Genera el XML (UTF-8) y lo valida; lanza {@link IllegalStateException} si no valida. */
    static byte[] generar(Cabecera cabecera, List<Adeudo> adeudos) {
        if (adeudos.isEmpty()) {
            throw new IllegalArgumentException("Una remesa necesita al menos un adeudo");
        }
        comprobarIdentificador(cabecera.msgId());
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try {
            XMLStreamWriter x = XMLOutputFactory.newFactory().createXMLStreamWriter(salida, "UTF-8");
            x.writeStartDocument("UTF-8", "1.0");
            x.writeStartElement("Document");
            x.writeDefaultNamespace(ESPACIO_NOMBRES);
            x.writeStartElement("CstmrDrctDbtInitn");

            x.writeStartElement("GrpHdr");
            texto(x, "MsgId", cabecera.msgId());
            texto(x, "CreDtTm", FECHA_HORA.format(cabecera.creado()));
            texto(x, "NbOfTxs", Integer.toString(adeudos.size()));
            texto(x, "CtrlSum", suma(adeudos).toPlainString());
            x.writeStartElement("InitgPty");
            texto(x, "Nm", CaracteresSepa.texto(cabecera.acreedorNombre(), 70));
            x.writeStartElement("Id");
            x.writeStartElement("OrgId");
            x.writeStartElement("Othr");
            texto(x, "Id", cabecera.acreedorId());
            x.writeEndElement();
            x.writeEndElement();
            x.writeEndElement();
            x.writeEndElement();
            x.writeEndElement();

            for (SecuenciaAdeudo secuencia : SecuenciaAdeudo.values()) {
                List<Adeudo> bloque = new ArrayList<>();
                adeudos.stream().filter(a -> a.secuencia() == secuencia).forEach(bloque::add);
                if (!bloque.isEmpty()) {
                    bloque(x, cabecera, secuencia, bloque);
                }
            }
            x.writeEndElement();
            x.writeEndElement();
            x.writeEndDocument();
            x.close();
        } catch (XMLStreamException e) {
            throw new IllegalStateException("No se ha podido escribir el fichero SEPA", e);
        }
        byte[] xml = salida.toByteArray();
        validar(xml);
        return xml;
    }

    /** Valida un XML contra el XSD oficial pain.008.001.08; {@link IllegalStateException} si no cumple. */
    static void validar(byte[] xml) {
        try {
            Validator v = ESQUEMA.newValidator();
            v.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            v.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            v.validate(new StreamSource(new ByteArrayInputStream(xml)));
        } catch (org.xml.sax.SAXParseException e) {
            // Sin el mensaje ni la causa: el validador copia en ellos el valor que falla (puede ser un IBAN).
            throw new IllegalStateException("El fichero SEPA no valida contra el XSD (línea " + e.getLineNumber()
                    + ", columna " + e.getColumnNumber() + ")");
        } catch (SAXException | IOException e) {
            throw new IllegalStateException("El fichero SEPA no valida contra el XSD ("
                    + e.getClass().getSimpleName() + ")");
        }
    }

    static BigDecimal suma(List<Adeudo> adeudos) {
        return adeudos.stream().map(Adeudo::importe).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
    }

    private static void bloque(XMLStreamWriter x, Cabecera c, SecuenciaAdeudo secuencia, List<Adeudo> adeudos)
            throws XMLStreamException {
        x.writeStartElement("PmtInf");
        texto(x, "PmtInfId", identificador(c.prefijoBloque() + "-" + secuencia.name()));
        texto(x, "PmtMtd", "DD");
        texto(x, "BtchBookg", "true");
        texto(x, "NbOfTxs", Integer.toString(adeudos.size()));
        texto(x, "CtrlSum", suma(adeudos).toPlainString());
        x.writeStartElement("PmtTpInf");
        x.writeStartElement("SvcLvl");
        texto(x, "Cd", "SEPA");
        x.writeEndElement();
        x.writeStartElement("LclInstrm");
        texto(x, "Cd", "CORE");
        x.writeEndElement();
        texto(x, "SeqTp", secuencia.name());
        x.writeEndElement();
        texto(x, "ReqdColltnDt", c.fechaCobro().toString());
        x.writeStartElement("Cdtr");
        texto(x, "Nm", CaracteresSepa.texto(c.acreedorNombre(), 70));
        x.writeEndElement();
        cuenta(x, "CdtrAcct", c.acreedorIban());
        agenteSinBic(x, "CdtrAgt");
        texto(x, "ChrgBr", "SLEV");
        x.writeStartElement("CdtrSchmeId");
        x.writeStartElement("Id");
        x.writeStartElement("PrvtId");
        x.writeStartElement("Othr");
        texto(x, "Id", c.acreedorId());
        x.writeStartElement("SchmeNm");
        texto(x, "Prtry", "SEPA");
        x.writeEndElement();
        x.writeEndElement();
        x.writeEndElement();
        x.writeEndElement();
        x.writeEndElement();
        for (Adeudo a : adeudos) {
            comprobarIdentificador(a.endToEndId());
            comprobarIdentificador(a.mandatoReferencia());
            x.writeStartElement("DrctDbtTxInf");
            x.writeStartElement("PmtId");
            texto(x, "EndToEndId", a.endToEndId());
            x.writeEndElement();
            x.writeStartElement("InstdAmt");
            x.writeAttribute("Ccy", "EUR");
            x.writeCharacters(a.importe().setScale(2).toPlainString());
            x.writeEndElement();
            x.writeStartElement("DrctDbtTx");
            x.writeStartElement("MndtRltdInf");
            texto(x, "MndtId", a.mandatoReferencia());
            texto(x, "DtOfSgntr", a.mandatoFechaFirma().toString());
            x.writeEndElement();
            x.writeEndElement();
            agenteSinBic(x, "DbtrAgt");
            x.writeStartElement("Dbtr");
            texto(x, "Nm", CaracteresSepa.texto(a.deudorNombre(), 70));
            x.writeEndElement();
            cuenta(x, "DbtrAcct", a.deudorIban());
            x.writeStartElement("RmtInf");
            texto(x, "Ustrd", CaracteresSepa.texto(a.concepto(), 140));
            x.writeEndElement();
            x.writeEndElement();
        }
        x.writeEndElement();
    }

    private static void cuenta(XMLStreamWriter x, String elemento, String iban) throws XMLStreamException {
        x.writeStartElement(elemento);
        x.writeStartElement("Id");
        texto(x, "IBAN", iban.replace(" ", "").toUpperCase(java.util.Locale.ROOT));
        x.writeEndElement();
        x.writeEndElement();
    }

    private static void agenteSinBic(XMLStreamWriter x, String elemento) throws XMLStreamException {
        x.writeStartElement(elemento);
        x.writeStartElement("FinInstnId");
        x.writeStartElement("Othr");
        texto(x, "Id", "NOTPROVIDED");
        x.writeEndElement();
        x.writeEndElement();
        x.writeEndElement();
    }

    private static void texto(XMLStreamWriter x, String elemento, String valor) throws XMLStreamException {
        x.writeStartElement(elemento);
        x.writeCharacters(valor);
        x.writeEndElement();
    }

    private static String identificador(String texto) {
        comprobarIdentificador(texto);
        return texto;
    }

    private static void comprobarIdentificador(String texto) {
        if (!CaracteresSepa.esIdentificador(texto)) {
            throw new IllegalArgumentException("Identificador SEPA no válido");
        }
    }

    private static Schema cargarEsquema() {
        try (InputStream xsd = GeneradorPain008.class.getResourceAsStream(XSD)) {
            if (xsd == null) {
                throw new IllegalStateException("Falta el XSD " + XSD);
            }
            SchemaFactory fabrica = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
            fabrica.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            fabrica.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            return fabrica.newSchema(new StreamSource(xsd));
        } catch (SAXException | IOException e) {
            throw new IllegalStateException("No se ha podido cargar el XSD " + XSD, e);
        }
    }
}

package es.mananta.facturacion;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.Source;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.bootstrap.DOMImplementationRegistry;
import org.w3c.dom.ls.DOMImplementationLS;
import org.w3c.dom.ls.LSInput;

/** Valida el contenido de un mensaje SOAP con los esquemas oficiales de la AEAT ({@code src/test/resources/aeat}). */
final class EsquemasAeat {

    /** La firma no se usa en VERI*FACTU; su esquema se sustituye para no salir a la red. */
    private static final String FIRMA = """
            <schema xmlns="http://www.w3.org/2001/XMLSchema" targetNamespace="http://www.w3.org/2000/09/xmldsig#">
              <element name="Signature" type="anyType"/></schema>""";
    private static final Schema ESQUEMA = cargar();

    private EsquemasAeat() {
    }

    static void validar(String sobre) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        Element raiz = f.newDocumentBuilder()
                .parse(new ByteArrayInputStream(sobre.getBytes(StandardCharsets.UTF_8))).getDocumentElement();
        Node cuerpo = raiz.getElementsByTagNameNS("http://schemas.xmlsoap.org/soap/envelope/", "Body").item(0);
        ESQUEMA.newValidator().validate(new DOMSource(cuerpo.getFirstChild()));
    }

    private static Schema cargar() {
        try {
            var ls = (DOMImplementationLS) DOMImplementationRegistry.newInstance().getDOMImplementation("LS");
            SchemaFactory f = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
            f.setResourceResolver((tipo, espacio, publico, sistema, base) -> {
                LSInput entrada = ls.createLSInput();
                entrada.setSystemId(sistema);
                if (sistema.contains("xmldsig")) {
                    entrada.setCharacterStream(new StringReader(FIRMA));
                } else {
                    entrada.setByteStream(recurso(sistema));
                }
                return entrada;
            });
            return f.newSchema(new Source[] {new StreamSource(recurso("RespuestaSuministro.xsd"), "RespuestaSuministro.xsd")});
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static InputStream recurso(String nombre) {
        return EsquemasAeat.class.getResourceAsStream("/aeat/" + nombre);
    }
}

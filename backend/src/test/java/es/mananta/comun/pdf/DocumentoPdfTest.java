package es.mananta.comun.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

/** Documento con membrete, texto con formato y libro con índice (S25). */
class DocumentoPdfTest {

    private static final DocumentoPdf.Membrete MEMBRETE = new DocumentoPdf.Membrete("Corporación de prueba", "CIF G00000000",
            new byte[] {1, 2, 3});

    @Test
    void elHtmlSaneadoSeEscribeConSuTextoYLoDemasComoTexto() {
        List<HtmlPdf.Parrafo> parrafos = HtmlPdf.parrafos("<h3>Punto 1</h3><p>Hola <strong>en <em>negrita</em></strong>"
                + "<br>y <u>subrayado</u> &amp; &#64; &lt;b&gt;</p><ol><li>Uno</li><li><p>Dos</p></li></ol>"
                + "<ul><li>Viñeta</li></ul><p><a href=\"https://ejemplo.org\">web</a> "
                + "<a href=\"https://ejemplo.org\">https://ejemplo.org</a></p><script>x</script>sin etiqueta < suelto");
        assertThat(parrafos).extracting(HtmlPdf.Parrafo::tipo).containsExactly(HtmlPdf.Tipo.SUBTITULO,
                HtmlPdf.Tipo.NORMAL, HtmlPdf.Tipo.ELEMENTO, HtmlPdf.Tipo.ELEMENTO, HtmlPdf.Tipo.ELEMENTO,
                HtmlPdf.Tipo.NORMAL, HtmlPdf.Tipo.NORMAL);
        assertThat(parrafos.get(0).trozos()).allMatch(HtmlPdf.Trozo::negrita);
        HtmlPdf.Parrafo segundo = parrafos.get(1);
        assertThat(texto(segundo)).isEqualTo("Hola en negritay subrayado & @ <b>");
        assertThat(segundo.trozos()).anyMatch(t -> t.negrita() && t.cursiva() && "negrita".equals(t.texto()));
        assertThat(segundo.trozos()).anyMatch(HtmlPdf.Trozo::salto);
        assertThat(segundo.trozos()).anyMatch(t -> t.subrayado() && "subrayado".equals(t.texto()));
        assertThat(parrafos.get(2).vineta()).isEqualTo("1.");
        assertThat(parrafos.get(3).vineta()).isEqualTo("2.");
        assertThat(texto(parrafos.get(3))).isEqualTo("Dos");
        assertThat(parrafos.get(4).vineta()).isEqualTo("•");
        assertThat(texto(parrafos.get(5))).isEqualTo("web (https://ejemplo.org) https://ejemplo.org");
        assertThat(texto(parrafos.get(6))).isEqualTo("xsin etiqueta < suelto");
        assertThat(HtmlPdf.parrafos(null)).isEmpty();
        assertThat(HtmlPdf.parrafos("<p>  </p>")).isEmpty();
    }

    @Test
    void unDocumentoLargoPasaDePaginaConPieYMarcaDeAgua() throws IOException {
        StringBuilder html = new StringBuilder();
        for (int i = 1; i <= 80; i++) {
            html.append("<p>Párrafo ").append(i).append(" con texto suficiente para ocupar una línea entera del acta y ")
                    .append("pasar a la siguiente.</p>");
        }
        html.append("<p>").append("palabramuylarga".repeat(20)).append("</p>");
        byte[] pdf = DocumentoPdf.generar(new DocumentoPdf.Documento(MEMBRETE, "Acta de prueba", "BORRADOR", List.of(
                new DocumentoPdf.Datos(List.of(new DocumentoPdf.Dato("Lugar", "Cuartel"), new DocumentoPdf.Dato("Vacío", " "))),
                new DocumentoPdf.Seccion("Orden del día"),
                new DocumentoPdf.Numerada(List.of("Lectura", "Ruegos")),
                new DocumentoPdf.Html(html.toString()),
                new DocumentoPdf.Texto("Zoë 李"),
                new DocumentoPdf.Firmas(List.of("Secretaría", "Presidencia")),
                new DocumentoPdf.Firmas(List.of())), "Pie de prueba", "Página %d de %d"));
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            int paginas = doc.getNumberOfPages();
            assertThat(paginas).isGreaterThan(2);
            String texto = new PDFTextStripper().getText(doc);
            assertThat(texto).contains("Corporación de prueba", "CIF G00000000", "Acta de prueba", "Cuartel",
                    "Orden del día", "Lectura", "Párrafo 80", "Zoë ?", "Secretaría", "Presidencia", "Pie de prueba",
                    "Página 1 de " + paginas, "Página " + paginas + " de " + paginas).doesNotContain("Vacío");
            assertThat(texto.split("BORRADOR", -1)).hasSize(paginas + 1);
            // Un logotipo que no se puede leer no rompe el documento: se omite.
            assertThat(doc.getPage(0).getResources().getXObjectNames()).isEmpty();
        }
    }

    @Test
    void elLibroLlevaIndiceConLaPaginaDeCadaDocumento() throws IOException {
        List<LibroPdf.Entrada> entradas = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            StringBuilder html = new StringBuilder();
            for (int p = 0; p < i * 30; p++) {
                html.append("<p>Contenido del documento ").append(i).append(", párrafo ").append(p).append(".</p>");
            }
            entradas.add(new LibroPdf.Entrada("Documento " + i, DocumentoPdf.generar(new DocumentoPdf.Documento(MEMBRETE,
                    "Documento número " + i, null, List.of(new DocumentoPdf.Html(html.toString())), null,
                    "Página %d de %d"))));
        }
        byte[] libro = LibroPdf.generar(MEMBRETE, "Libro de prueba", "Tres documentos", "%s · página %d",
                "Página %d de %d", entradas);
        try (PDDocument doc = Loader.loadPDF(libro)) {
            PDFTextStripper lector = new PDFTextStripper();
            lector.setStartPage(1);
            lector.setEndPage(1);
            String portada = lector.getText(doc);
            assertThat(portada).contains("Libro de prueba", "Tres documentos", "Documento 1 · página 2");
            int segundo = Integer.parseInt(portada.replaceAll("(?s).*Documento 2 · página (\\d+).*", "$1"));
            int tercero = Integer.parseInt(portada.replaceAll("(?s).*Documento 3 · página (\\d+).*", "$1"));
            lector.setStartPage(segundo);
            lector.setEndPage(segundo);
            assertThat(lector.getText(doc)).contains("Documento número 2");
            lector.setStartPage(tercero);
            lector.setEndPage(tercero);
            assertThat(lector.getText(doc)).contains("Documento número 3");
            assertThat(doc.getDocumentInformation().getTitle()).isEqualTo("Libro de prueba");
        }
    }

    private static String texto(HtmlPdf.Parrafo parrafo) {
        StringBuilder sb = new StringBuilder();
        parrafo.trozos().forEach(t -> sb.append(t.texto()));
        return sb.toString().strip();
    }
}

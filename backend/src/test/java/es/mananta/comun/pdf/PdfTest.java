package es.mananta.comun.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

/** Listados en tabla y etiquetas (S19). */
class PdfTest {

    private static final TablaPdf.Cabecera CABECERA = new TablaPdf.Cabecera("Corporación de prueba", "Listado",
            "Sacado hoy", "Página %d de %d");

    @Test
    void unaTablaLargaOcupaVariasPaginasConElPieEnCadaUna() throws IOException {
        List<List<String>> filas = new ArrayList<>();
        for (int i = 1; i <= 120; i++) {
            filas.add(List.of(Integer.toString(i), "Hermano " + i));
        }
        byte[] pdf = TablaPdf.generar(CABECERA,
                List.of(new TablaPdf.Columna("Nº", 1), new TablaPdf.Columna("Nombre", 3)), filas, false);
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            int paginas = doc.getNumberOfPages();
            assertThat(paginas).isGreaterThan(1);
            String texto = new PDFTextStripper().getText(doc);
            assertThat(texto).contains("Corporación de prueba", "Hermano 1", "Hermano 120",
                    "Página 1 de " + paginas, "Página " + paginas + " de " + paginas);
            // El encabezado de columnas se repite en cada página.
            assertThat(texto.split("Nombre", -1)).hasSize(paginas + 1);
            assertThat(doc.getPage(0).getMediaBox().getWidth()).isLessThan(doc.getPage(0).getMediaBox().getHeight());
        }
    }

    @Test
    void apaisadaYConTextosQueNoCabenNiAdmiteLaFuente() throws IOException {
        String largo = "Calle de la Virgen de los Dolores número 123, segundo izquierda, 41500 Puente Genil, Córdoba";
        byte[] pdf = TablaPdf.generar(CABECERA, List.of(new TablaPdf.Columna("Dirección", 1),
                new TablaPdf.Columna("Nombre", 1)), List.of(List.of(largo, "Zoë 李 ¿Ñandú?\tfin"),
                        new ArrayList<>(java.util.Arrays.asList(null, "Sin dirección"))), true);
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getPage(0).getMediaBox().getWidth()).isGreaterThan(doc.getPage(0).getMediaBox().getHeight());
            String texto = new PDFTextStripper().getText(doc);
            assertThat(texto).contains("Zoë ? ¿Ñandú? fin", "Sin dirección", "Virgen");
        }
    }

    @Test
    void sinColumnasNoHayTabla() {
        assertThatThrownBy(() -> TablaPdf.generar(CABECERA, List.of(), List.of(), false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void lasEtiquetasEmpiezanEnLaPosicionIndicadaYSaltanDeHoja() throws IOException {
        List<List<String>> etiquetas = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            etiquetas.add(List.of("Hermano " + i, "Calle " + i, "41500 Puente Genil"));
        }
        try (PDDocument doc = Loader.loadPDF(EtiquetasPdf.generar("Etiquetas", etiquetas, 1))) {
            assertThat(doc.getNumberOfPages()).isEqualTo(2);
        }
        try (PDDocument doc = Loader.loadPDF(EtiquetasPdf.generar("Etiquetas", etiquetas.subList(0, 3), 23))) {
            assertThat(doc.getNumberOfPages()).isEqualTo(2);
            PDFTextStripper primera = new PDFTextStripper();
            primera.setEndPage(1);
            assertThat(primera.getText(doc)).contains("Hermano 1", "Hermano 2").doesNotContain("Hermano 3");
        }
        try (PDDocument doc = Loader.loadPDF(EtiquetasPdf.generar("Etiquetas", etiquetas.subList(0, 24), 1))) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
        }
    }

    @Test
    void laPosicionInicialTieneQueEstarEnLaHoja() {
        assertThatThrownBy(() -> EtiquetasPdf.generar("Etiquetas", List.of(), 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EtiquetasPdf.generar("Etiquetas", List.of(), 25)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unaPalabraMasLargaQueLaLineaSeCortaYElSobranteAcabaEnPuntosSuspensivos() {
        List<String> lineas = TextoPdf.lineas("A".repeat(200), TextoPdf.NORMAL, 9, 50, 3);
        assertThat(lineas).hasSize(3);
        assertThat(lineas.getLast()).endsWith("…");
        lineas.forEach(l -> assertThat(TextoPdf.ancho(l, TextoPdf.NORMAL, 9)).isLessThanOrEqualTo(50));
        assertThat(TextoPdf.lineas("", TextoPdf.NORMAL, 9, 50, 3)).isEmpty();
        assertThat(TextoPdf.limpio("a\u0007b\nc", TextoPdf.NORMAL)).isEqualTo("ab c");
    }
}

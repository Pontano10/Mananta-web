package es.mananta.comun.ficheros;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** El tipo se decide por el contenido y tiene que coincidir con la extensión. */
class DetectorTipoTest {

    @TempDir
    Path carpeta;

    @Test
    void reconoceCadaTipoAdmitidoPorSuContenido() throws IOException {
        assertThat(detectar(MuestrasFicheros.pdf(), "acta.pdf")).contains(TipoFichero.PDF);
        assertThat(detectar(MuestrasFicheros.png(), "logo.PNG")).contains(TipoFichero.PNG);
        assertThat(detectar(MuestrasFicheros.jpeg(), "foto.jpeg")).contains(TipoFichero.JPEG);
        assertThat(detectar(MuestrasFicheros.jpeg(), "foto.jpg")).contains(TipoFichero.JPEG);
        assertThat(detectar(MuestrasFicheros.webp(), "foto.webp")).contains(TipoFichero.WEBP);
        assertThat(detectar(MuestrasFicheros.docx(), "carta.docx")).contains(TipoFichero.DOCX);
        assertThat(detectar(MuestrasFicheros.xlsx(), "cuentas.xlsx")).contains(TipoFichero.XLSX);
        assertThat(detectar(MuestrasFicheros.csv(), "censo.csv")).contains(TipoFichero.CSV);
    }

    @Test
    void unEjecutableRenombradoAPdfSeRechaza() throws IOException {
        assertThat(detectar(MuestrasFicheros.ejecutable(), "factura.pdf")).isEmpty();
    }

    @Test
    void elContenidoTieneQueCoincidirConLaExtension() throws IOException {
        assertThat(detectar(MuestrasFicheros.png(), "acta.pdf")).isEmpty();
        assertThat(detectar(MuestrasFicheros.pdf(), "logo.png")).isEmpty();
        assertThat(detectar(MuestrasFicheros.xlsx(), "carta.docx")).isEmpty();
        assertThat(detectar(MuestrasFicheros.zipCualquiera(), "carta.docx")).isEmpty();
    }

    @Test
    void noAdmiteContenidoActivoNiExtensionesDesconocidas() throws IOException {
        assertThat(detectar(MuestrasFicheros.svgConScript(), "logo.svg")).isEmpty();
        assertThat(detectar(MuestrasFicheros.svgConScript(), "logo.png")).isEmpty();
        assertThat(detectar(MuestrasFicheros.csv(), "pagina.html")).isEmpty();
        assertThat(detectar(MuestrasFicheros.pdf(), "sin-extension")).isEmpty();
        assertThat(detectar(MuestrasFicheros.docxConMacros(), "carta.docx")).as("documento con macros").isEmpty();
    }

    @Test
    void unCsvTieneQueSerTextoUtf8SinCaracteresDeControl() throws IOException {
        assertThat(detectar(new byte[] {'a', ';', 0, 'b'}, "datos.csv")).isEmpty();
        assertThat(detectar(new byte[] {'a', (byte) 0xC3, '(', 'b'}, "datos.csv")).as("UTF-8 mal formado").isEmpty();
        assertThat(detectar(MuestrasFicheros.ejecutable(), "datos.csv")).isEmpty();
    }

    private Optional<TipoFichero> detectar(byte[] contenido, String nombre) throws IOException {
        Path fichero = Files.write(carpeta.resolve("subida-" + System.nanoTime()), contenido);
        return DetectorTipo.detectar(fichero, nombre);
    }
}

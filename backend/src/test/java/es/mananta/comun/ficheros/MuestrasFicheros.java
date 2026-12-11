package es.mananta.comun.ficheros;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Contenidos mínimos de cada tipo, generados en la prueba (sin ficheros reales ni datos personales). */
public final class MuestrasFicheros {

    private MuestrasFicheros() {
    }

    public static byte[] pdf() {
        return "%PDF-1.7\n1 0 obj << /Type /Catalog >> endobj\ntrailer << /Root 1 0 R >>\n%%EOF\n"
                .getBytes(StandardCharsets.US_ASCII);
    }

    public static byte[] png() {
        return new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'};
    }

    public static byte[] jpeg() {
        return new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0};
    }

    public static byte[] webp() {
        return new byte[] {'R', 'I', 'F', 'F', 4, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};
    }

    /** Cabecera de un ejecutable de Windows (MZ). */
    public static byte[] ejecutable() {
        byte[] datos = new byte[256];
        datos[0] = 'M';
        datos[1] = 'Z';
        return datos;
    }

    public static byte[] docx() {
        return zip("[Content_Types].xml", "word/document.xml");
    }

    public static byte[] docxConMacros() {
        return zip("[Content_Types].xml", "word/document.xml", "word/vbaProject.bin");
    }

    public static byte[] xlsx() {
        return zip("[Content_Types].xml", "xl/workbook.xml");
    }

    public static byte[] zipCualquiera() {
        return zip("leeme.txt");
    }

    public static byte[] csv() {
        return "nombre;cuota\nHermano de prueba;12,50\n".getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] svgConScript() {
        return "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] zip(String... entradas) {
        try (ByteArrayOutputStream salida = new ByteArrayOutputStream();
                ZipOutputStream zip = new ZipOutputStream(salida)) {
            for (String entrada : entradas) {
                zip.putNextEntry(new ZipEntry(entrada));
                zip.write("<x/>".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            zip.finish();
            return salida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

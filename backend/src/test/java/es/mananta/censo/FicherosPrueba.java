package es.mananta.censo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;

/** Ficheros de importación para las pruebas (S18). Todos los datos son ficticios. */
final class FicherosPrueba {

    private FicherosPrueba() {
    }

    /** Libro de Excel con una hoja y las filas indicadas (la primera, el encabezado). */
    static byte[] xlsx(List<List<Object>> filas) throws IOException {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        Workbook libro = new Workbook(salida, "Pruebas", "1.0");
        Worksheet hoja = libro.newWorksheet("Hermanos");
        for (int f = 0; f < filas.size(); f++) {
            List<Object> fila = filas.get(f);
            for (int c = 0; c < fila.size(); c++) {
                Object valor = fila.get(c);
                if (valor instanceof Number n) {
                    hoja.value(f, c, n);
                } else if (valor instanceof java.time.LocalDate d) {
                    hoja.value(f, c, d);
                    hoja.style(f, c).format("dd/mm/yyyy").set();
                } else if (valor != null) {
                    hoja.value(f, c, valor.toString());
                }
            }
        }
        libro.finish();
        return salida.toByteArray();
    }

    static byte[] csv(String texto) {
        return texto.getBytes(StandardCharsets.UTF_8);
    }

    /** ZIP con una entrada enorme de ceros: pesa poco y descomprimido pasa del límite. */
    static byte[] bombaZip() throws IOException {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(salida)) {
            zip.putNextEntry(new ZipEntry("xl/workbook.xml"));
            zip.write("<workbook/>".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("xl/worksheets/sheet1.xml"));
            byte[] ceros = new byte[1024 * 1024];
            for (int i = 0; i < 60; i++) {
                zip.write(ceros);
            }
            zip.closeEntry();
        }
        return salida.toByteArray();
    }
}

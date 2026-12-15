package es.mananta.censo;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.List;
import java.util.stream.Stream;

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;
import org.dhatim.fastexcel.reader.Cell;
import org.dhatim.fastexcel.reader.CellType;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;

/**
 * Lee la primera hoja de un {@code .xlsx} o un {@code .csv} y devuelve el encabezado y las filas como
 * texto (S18). Decide el formato por el contenido, nunca por el nombre ni por el tipo que dice el
 * navegador. Antes de abrir un {@code .xlsx} recorre el ZIP contando los bytes reales descomprimidos para
 * rechazar las «bombas ZIP»; el lector de Excel no resuelve DTD ni entidades externas.
 */
final class LectorFicheroCenso {

    /** Tamaño máximo del fichero subido. */
    static final int TAMANO_MAXIMO = 5 * 1024 * 1024;
    /** Filas de datos como máximo (sin contar el encabezado). */
    static final int FILAS_MAXIMAS = 5_000;
    /** Bytes descomprimidos como máximo dentro de un {@code .xlsx}. */
    static final long DESCOMPRIMIDO_MAXIMO = 50L * 1024 * 1024;
    /** Relación máxima entre lo descomprimido y el tamaño del fichero. */
    static final long RELACION_MAXIMA = 100;
    private static final int ENTRADAS_MAXIMAS = 1_000;
    private static final int COLUMNAS_MAXIMAS = 100;

    private static final byte[] FIRMA_ZIP = {'P', 'K', 3, 4};
    private static final byte[] FIRMA_OLE2 = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0};
    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

    /** Una fila con su número tal y como se ve en la hoja de cálculo (el encabezado es la 1). */
    record FilaCruda(int fila, List<String> celdas) {
    }

    record Contenido(List<String> encabezado, List<FilaCruda> filas) {
    }

    private LectorFicheroCenso() {
    }

    static Contenido leer(byte[] datos) {
        if (datos == null || datos.length == 0) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_VACIO);
        }
        if (datos.length > TAMANO_MAXIMO) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_DEMASIADO_GRANDE,
                    "El fichero no puede pasar de 5 MB. Divídelo en varios más pequeños.");
        }
        if (empiezaPor(datos, FIRMA_OLE2)) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO,
                    "Es un Excel antiguo (.xls). Guárdalo como «Libro de Excel (.xlsx)» o como CSV y vuelve a subirlo.");
        }
        Contenido contenido = empiezaPor(datos, FIRMA_ZIP) ? leerXlsx(datos) : leerCsv(datos);
        if (contenido.filas().isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_VACIO);
        }
        return contenido;
    }

    // --- Excel -----------------------------------------------------------------------------------

    private static Contenido leerXlsx(byte[] datos) {
        revisarZip(datos);
        try (ReadableWorkbook libro = new ReadableWorkbook(new ByteArrayInputStream(datos));
                Stream<Row> filas = libro.getFirstSheet().openStream()) {
            List<String> encabezado = null;
            List<FilaCruda> resultado = new ArrayList<>();
            Iterator<Row> it = filas.iterator();
            while (it.hasNext()) {
                Row fila = it.next();
                List<String> celdas = celdas(fila);
                if (vacia(celdas)) {
                    continue;
                }
                if (encabezado == null) {
                    encabezado = celdas;
                    continue;
                }
                anadir(resultado, new FilaCruda(fila.getRowNum(), celdas));
            }
            return new Contenido(encabezado == null ? List.of() : encabezado, resultado);
        } catch (ExcepcionNegocio e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO);
        }
    }

    private static List<String> celdas(Row fila) {
        int total = Math.min(fila.getCellCount(), COLUMNAS_MAXIMAS);
        List<String> celdas = new ArrayList<>(total);
        for (int i = 0; i < total; i++) {
            celdas.add(texto(fila.getCell(i)));
        }
        return celdas;
    }

    /** Valor de la celda como texto. Las fechas de Excel llegan como su número de serie. */
    private static String texto(Cell celda) {
        if (celda == null || celda.getType() == CellType.EMPTY || celda.getType() == CellType.ERROR) {
            return "";
        }
        if (celda.getType() == CellType.NUMBER) {
            BigDecimal numero = celda.asNumber();
            return numero == null ? "" : numero.stripTrailingZeros().toPlainString();
        }
        // Una fórmula cuenta por su último valor calculado, como texto: nunca se evalúa.
        String valor = celda.getType() == CellType.FORMULA ? celda.getRawValue() : celda.getText();
        return valor == null ? "" : valor.strip();
    }

    /**
     * Recorre el ZIP leyendo de verdad cada entrada (los tamaños de la cabecera pueden mentir) y corta en
     * cuanto se pasa de los límites. Exige que sea un libro de Excel.
     */
    static void revisarZip(byte[] datos) {
        long limite = Math.min(DESCOMPRIMIDO_MAXIMO, Math.max((long) datos.length, 1L) * RELACION_MAXIMA);
        long total = 0;
        int entradas = 0;
        boolean libro = false;
        byte[] buffer = new byte[8192];
        // Se lee el directorio central (como Excel), no las cabeceras locales: el escritor en streaming de
        // muchos programas deja los tamaños a cero en ellas.
        try (ZipFile zip = ZipFile.builder().setSeekableByteChannel(new SeekableInMemoryByteChannel(datos)).get()) {
            Enumeration<ZipArchiveEntry> lista = zip.getEntries();
            while (lista.hasMoreElements()) {
                ZipArchiveEntry entrada = lista.nextElement();
                if (++entradas > ENTRADAS_MAXIMAS) {
                    throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO);
                }
                libro |= "xl/workbook.xml".equals(entrada.getName());
                try (InputStream contenido = zip.getInputStream(entrada)) {
                    int leidos;
                    while ((leidos = contenido.read(buffer)) > 0) {
                        total += leidos;
                        if (total > limite) {
                            throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO);
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof ExcepcionNegocio negocio) {
                throw negocio;
            }
            throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO);
        }
        if (!libro) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO);
        }
    }

    // --- CSV -------------------------------------------------------------------------------------

    private static Contenido leerCsv(byte[] datos) {
        String texto = decodificar(datos);
        if (texto.indexOf('\0') >= 0) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO);
        }
        char separador = separador(texto);
        List<String> encabezado = null;
        List<FilaCruda> filas = new ArrayList<>();
        int i = 0;
        int linea = 1;
        int longitud = texto.length();
        while (i < longitud) {
            int inicio = linea;
            List<String> celdas = new ArrayList<>();
            StringBuilder actual = new StringBuilder();
            boolean comillas = false;
            boolean finRegistro = false;
            while (i < longitud && !finRegistro) {
                char c = texto.charAt(i++);
                if (comillas) {
                    if (c == '"') {
                        if (i < longitud && texto.charAt(i) == '"') {
                            actual.append('"');
                            i++;
                        } else {
                            comillas = false;
                        }
                    } else {
                        if (c == '\n') {
                            linea++;
                        }
                        actual.append(c);
                    }
                } else if (c == '"' && actual.isEmpty()) {
                    comillas = true;
                } else if (c == separador) {
                    celdas.add(actual.toString().strip());
                    actual.setLength(0);
                } else if (c == '\r' || c == '\n') {
                    if (c == '\r' && i < longitud && texto.charAt(i) == '\n') {
                        i++;
                    }
                    linea++;
                    finRegistro = true;
                } else {
                    actual.append(c);
                }
                if (celdas.size() > COLUMNAS_MAXIMAS) {
                    throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO);
                }
            }
            if (comillas) {
                throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO,
                        "Hay unas comillas sin cerrar en la fila " + inicio + ".");
            }
            celdas.add(actual.toString().strip());
            if (vacia(celdas)) {
                continue;
            }
            if (encabezado == null) {
                encabezado = celdas;
            } else {
                anadir(filas, new FilaCruda(inicio, celdas));
            }
        }
        return new Contenido(encabezado == null ? List.of() : encabezado, filas);
    }

    /** UTF-8 (con o sin BOM) si es válido; si no, Windows-1252, que es lo que guarda Excel en español. */
    static String decodificar(byte[] datos) {
        int desde = datos.length >= 3 && (datos[0] & 0xFF) == 0xEF && (datos[1] & 0xFF) == 0xBB
                && (datos[2] & 0xFF) == 0xBF ? 3 : 0;
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(datos, desde, datos.length - desde))
                    .toString();
        } catch (CharacterCodingException e) {
            return new String(datos, WINDOWS_1252);
        }
    }

    /** «;» o «,», según cuál aparezca más en la primera línea fuera de comillas. */
    private static char separador(String texto) {
        int puntoYComa = 0;
        int coma = 0;
        boolean comillas = false;
        for (int i = 0; i < texto.length(); i++) {
            char c = texto.charAt(i);
            if (c == '"') {
                comillas = !comillas;
            } else if (!comillas && (c == '\n' || c == '\r')) {
                break;
            } else if (!comillas && c == ';') {
                puntoYComa++;
            } else if (!comillas && c == ',') {
                coma++;
            }
        }
        return coma > puntoYComa ? ',' : ';';
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private static void anadir(List<FilaCruda> filas, FilaCruda fila) {
        if (filas.size() >= FILAS_MAXIMAS) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_FILAS,
                    "El fichero no puede tener más de 5.000 filas. Divídelo en varios más pequeños.");
        }
        filas.add(fila);
    }

    private static boolean vacia(List<String> celdas) {
        return celdas.stream().allMatch(String::isBlank);
    }

    private static boolean empiezaPor(byte[] datos, byte[] firma) {
        return datos.length >= firma.length && Arrays.equals(datos, 0, firma.length, firma, 0, firma.length);
    }
}

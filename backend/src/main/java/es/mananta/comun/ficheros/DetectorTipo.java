package es.mananta.comun.ficheros;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * Decide el tipo real de un fichero por su contenido (firma o estructura) y exige que coincida con la
 * extensión del nombre. No confía en el {@code Content-Type} que envía el navegador.
 */
final class DetectorTipo {

    private static final byte[] FIRMA_PDF = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] FIRMA_PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final byte[] FIRMA_JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] FIRMA_ZIP = {'P', 'K', 3, 4};

    private DetectorTipo() {
    }

    /**
     * Tipo del fichero si su contenido es de un tipo conocido y coincide con la extensión del nombre;
     * vacío en cualquier otro caso (extensión desconocida, contenido distinto, fichero dañado).
     */
    static Optional<TipoFichero> detectar(Path fichero, String nombreOriginal) {
        String extension = extension(nombreOriginal);
        Optional<TipoFichero> segunNombre = Arrays.stream(TipoFichero.values())
                .filter(tipo -> tipo.admiteExtension(extension))
                .findFirst();
        return segunNombre.filter(tipo -> contenidoEs(tipo, fichero));
    }

    static String extension(String nombre) {
        int punto = nombre.lastIndexOf('.');
        return punto < 0 ? "" : nombre.substring(punto + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean contenidoEs(TipoFichero tipo, Path fichero) {
        try {
            byte[] cabecera = cabecera(fichero, 12);
            return switch (tipo) {
                case PDF -> empiezaPor(cabecera, FIRMA_PDF);
                case PNG -> empiezaPor(cabecera, FIRMA_PNG);
                case JPEG -> empiezaPor(cabecera, FIRMA_JPEG);
                case WEBP -> esWebp(cabecera);
                case DOCX -> empiezaPor(cabecera, FIRMA_ZIP) && esOfficeOpenXml(fichero, "word/document.xml", "word/");
                case XLSX -> empiezaPor(cabecera, FIRMA_ZIP) && esOfficeOpenXml(fichero, "xl/workbook.xml", "xl/");
                case CSV -> esTextoUtf8(fichero);
            };
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] cabecera(Path fichero, int longitud) throws IOException {
        try (InputStream entrada = Files.newInputStream(fichero)) {
            return entrada.readNBytes(longitud);
        }
    }

    private static boolean empiezaPor(byte[] datos, byte[] firma) {
        return datos.length >= firma.length && Arrays.equals(datos, 0, firma.length, firma, 0, firma.length);
    }

    private static boolean esWebp(byte[] cabecera) {
        return cabecera.length >= 12
                && new String(cabecera, 0, 4, StandardCharsets.US_ASCII).equals("RIFF")
                && new String(cabecera, 8, 4, StandardCharsets.US_ASCII).equals("WEBP");
    }

    /**
     * Documento de Office Open XML sin macros: tiene el índice de tipos y la parte principal, y no lleva
     * proyecto VBA. Solo se leen los nombres de las entradas, sin descomprimir nada.
     */
    private static boolean esOfficeOpenXml(Path fichero, String partePrincipal, String carpeta) {
        try (ZipFile zip = new ZipFile(fichero.toFile())) {
            return zip.getEntry("[Content_Types].xml") != null
                    && zip.getEntry(partePrincipal) != null
                    && zip.getEntry(carpeta + "vbaProject.bin") == null;
        } catch (ZipException e) {
            return false;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Texto UTF-8 válido sin caracteres de control (salvo tabulador y saltos de línea). */
    private static boolean esTextoUtf8(Path fichero) throws IOException {
        var decodificador = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try (Reader lector = new java.io.InputStreamReader(Files.newInputStream(fichero), decodificador)) {
            char[] bloque = new char[8192];
            for (int leidos = lector.read(bloque); leidos >= 0; leidos = lector.read(bloque)) {
                for (int i = 0; i < leidos; i++) {
                    char c = bloque[i];
                    if (Character.isISOControl(c) && c != '\t' && c != '\n' && c != '\r') {
                        return false;
                    }
                }
            }
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }
}

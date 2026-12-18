package es.mananta.tesoreria;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;

import es.mananta.comun.pdf.InformePdf;

/**
 * Escribe los informes de tesorería (S35) en Excel y en PDF a partir de las mismas tablas, para que los dos formatos
 * digan exactamente lo mismo. En Excel los importes, porcentajes y fechas van como números y fechas de verdad; en PDF,
 * con formato español.
 */
final class ExportadorInformes {

    /** Porcentaje (p. ej. 12,5): en Excel como número con un decimal y en PDF con «%». */
    record Porcentaje(BigDecimal valor) {
    }

    /** Una columna: título, peso del ancho en el PDF y si es numérica. */
    record Columna(String titulo, float peso, boolean numerica) {
    }

    /** Una fila de valores (texto, número, importe, porcentaje o fecha); {@code total} = destacada. */
    record Fila(List<Object> valores, boolean total) {
        static Fila de(Object... valores) {
            return new Fila(java.util.Arrays.asList(valores), false);
        }

        static Fila total(Object... valores) {
            return new Fila(java.util.Arrays.asList(valores), true);
        }
    }

    /** Una tabla: título (en el PDF), nombre de la hoja (en Excel), columnas, filas y texto si está vacía. */
    record Tabla(String titulo, String hoja, List<Columna> columnas, List<Fila> filas, String vacia) {
    }

    private ExportadorInformes() {
    }

    /** Un libro de Excel con una hoja por tabla (las tablas sin hoja se añaden a la hoja anterior). */
    static byte[] excel(List<Tabla> tablas) {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try {
            Workbook libro = new Workbook(salida, "Mananta", "1.0");
            Set<String> usadas = new HashSet<>();
            Worksheet hoja = null;
            int fila = 0;
            for (Tabla tabla : tablas) {
                if (hoja == null || tabla.hoja() != null) {
                    hoja = libro.newWorksheet(nombreHoja(tabla.hoja() == null ? tabla.titulo() : tabla.hoja(), usadas));
                    fila = 0;
                } else {
                    fila++;
                    if (tabla.titulo() != null) {
                        hoja.value(fila, 0, tabla.titulo());
                        hoja.style(fila, 0).bold().set();
                        fila++;
                    }
                }
                fila = escribir(hoja, fila, tabla);
            }
            libro.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return salida.toByteArray();
    }

    private static int escribir(Worksheet hoja, int inicio, Tabla tabla) {
        int fila = inicio;
        for (int c = 0; c < tabla.columnas().size(); c++) {
            Columna col = tabla.columnas().get(c);
            hoja.value(fila, c, col.titulo());
            hoja.style(fila, c).bold().fillColor("DDEBF7").set();
            hoja.width(c, Math.max(14, Math.min(42, col.numerica() ? col.titulo().length() + 4 : col.peso() * 6)));
        }
        if (inicio == 0) {
            hoja.freezePane(0, 1);
        }
        fila++;
        for (Fila f : tabla.filas()) {
            for (int c = 0; c < f.valores().size(); c++) {
                Object v = f.valores().get(c);
                String formato = null;
                if (v instanceof Porcentaje p) {
                    v = p.valor();
                    formato = "0.0";
                }
                if (v == null) {
                    continue;
                }
                switch (v) {
                    case BigDecimal importe -> {
                        hoja.value(fila, c, importe);
                        formato = formato == null ? "#,##0.00" : formato;
                    }
                    case LocalDate fecha -> {
                        hoja.value(fila, c, fecha);
                        formato = "dd/mm/yyyy";
                    }
                    case Number n -> hoja.value(fila, c, n);
                    default -> hoja.value(fila, c, v.toString());
                }
                var estilo = hoja.style(fila, c);
                if (formato != null) {
                    estilo = estilo.format(formato);
                }
                if (f.total()) {
                    estilo = estilo.bold();
                }
                if (formato != null || f.total()) {
                    estilo.set();
                }
            }
            fila++;
        }
        return fila;
    }

    private static String nombreHoja(String nombre, Set<String> usadas) {
        String base = nombre == null || nombre.isBlank() ? "Hoja" : nombre.replaceAll("[\\\\/?*\\[\\]:]", " ").strip();
        base = base.length() > 28 ? base.substring(0, 28) : base;
        String candidato = base;
        for (int i = 2; !usadas.add(candidato.toLowerCase(java.util.Locale.ROOT)); i++) {
            candidato = base + " " + i;
        }
        return candidato;
    }

    /** El PDF del informe con el membrete de la entidad. */
    static byte[] pdf(String entidad, byte[] logo, String titulo, String detalle, String marca, List<Tabla> tablas,
            boolean apaisado) {
        List<InformePdf.Tabla> pdf = new ArrayList<>();
        for (Tabla t : tablas) {
            List<InformePdf.Columna> columnas = t.columnas().stream()
                    .map(c -> new InformePdf.Columna(c.titulo(), c.peso(), c.numerica())).toList();
            List<InformePdf.Fila> filas = t.filas().stream()
                    .map(f -> new InformePdf.Fila(f.valores().stream().map(ExportadorInformes::texto).toList(), f.total()))
                    .toList();
            pdf.add(new InformePdf.Tabla(t.titulo(), columnas, filas, t.vacia()));
        }
        return InformePdf.generar(new InformePdf.Informe(entidad, logo, titulo, detalle, marca, pdf,
                TextosTesoreria.texto("informe.pie"), apaisado));
    }

    static String texto(Object v) {
        return switch (v) {
            case null -> "";
            case BigDecimal importe -> TextosTesoreria.importe(importe);
            case Porcentaje p -> p.valor() == null ? "" : TextosTesoreria.porcentaje(p.valor());
            case LocalDate fecha -> TextosTesoreria.fecha(fecha);
            default -> v.toString();
        };
    }
}

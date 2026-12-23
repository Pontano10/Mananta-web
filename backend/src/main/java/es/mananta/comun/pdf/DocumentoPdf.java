package es.mananta.comun.pdf;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageContentStream.AppendMode;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.util.Matrix;

/**
 * Documento de texto en A4 con membrete (S25): logotipo y nombre de la entidad en la primera página, título,
 * bloques (datos, listas, texto con formato saneado, firmas) y pie en cada página con «Página X de Y».
 * Opcionalmente, una marca de agua en diagonal (p. ej. «BORRADOR»). No conoce el dominio: el módulo que lo
 * usa le pasa los textos ya traducidos.
 */
public final class DocumentoPdf {

    /** Cabecera de la primera página. {@code logo} es PNG o JPEG; si no se puede leer, se omite. */
    public record Membrete(String entidad, String detalle, byte[] logo) {
    }

    /** Un dato con su etiqueta («Lugar: Cuartel»). */
    public record Dato(String etiqueta, String valor) {
    }

    /** Bloque del cuerpo del documento. */
    public sealed interface Bloque permits Seccion, Datos, Numerada, Html, Texto, Firmas {
    }

    /** Título de sección. */
    public record Seccion(String texto) implements Bloque {
    }

    /** Tabla de dos columnas: etiqueta en negrita y valor. */
    public record Datos(List<Dato> datos) implements Bloque {
    }

    /** Lista numerada de textos sin formato. */
    public record Numerada(List<String> elementos) implements Bloque {
    }

    /** HTML ya saneado (subconjunto de {@code SaneadorHtml}). */
    public record Html(String html) implements Bloque {
    }

    /** Párrafo de texto sin formato. */
    public record Texto(String texto) implements Bloque {
    }

    /** Espacio para firmar con el cargo debajo de cada línea. */
    public record Firmas(List<String> cargos) implements Bloque {
    }

    /**
     * Documento completo. {@code formatoPagina} lleva dos {@code %d} (página y total); {@code pie} va a la
     * izquierda (puede ser nulo); {@code marcaAgua}, nula si no lleva.
     * {@code codigo}, nulo si no lleva, va arriba del todo de la primera página.
     */
    public record Documento(Membrete membrete, String titulo, String marcaAgua, List<Bloque> bloques, String pie,
            String formatoPagina, CodigoQr codigo) {

        public Documento(Membrete membrete, String titulo, String marcaAgua, List<Bloque> bloques, String pie,
                String formatoPagina) {
            this(membrete, titulo, marcaAgua, bloques, pie, formatoPagina, null);
        }
    }

    /** Código QR (S43) con un texto encima y otro debajo. {@code modulos[fila][columna]}, sin margen. */
    public record CodigoQr(String encima, boolean[][] modulos, float ladoMm, String debajo) {
    }

    static final PDFont CURSIVA = new PDType1Font(Standard14Fonts.FontName.HELVETICA_OBLIQUE);
    static final PDFont NEGRITA_CURSIVA = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD_OBLIQUE);
    private static final PDRectangle FORMATO = PDRectangle.A4;
    private static final float MARGEN = 20 * TextoPdf.MM;
    private static final float FONDO = MARGEN + 10;
    private static final float TAMANO = 10.5f;
    private static final float INTERLINEA = 14f;
    private static final float SANGRIA = 16f;

    private final PDDocument documento;
    private final float ancho = FORMATO.getWidth() - 2 * MARGEN;
    private PDPageContentStream lienzo;
    private float y;

    private DocumentoPdf(PDDocument documento) {
        this.documento = documento;
    }

    /** Genera el PDF. */
    public static byte[] generar(Documento datos) {
        try (PDDocument doc = new PDDocument()) {
            doc.getDocumentInformation().setTitle(TextoPdf.limpio(datos.titulo(), TextoPdf.NORMAL));
            doc.getDocumentInformation().setProducer("Mananta");
            DocumentoPdf pdf = new DocumentoPdf(doc);
            pdf.escribir(datos);
            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            doc.save(salida);
            return salida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void escribir(Documento datos) throws IOException {
        nuevaPagina();
        if (datos.codigo() != null) {
            codigo(datos.codigo());
        }
        membrete(datos.membrete());
        y -= 10;
        for (String linea : TextoPdf.lineas(TextoPdf.limpio(datos.titulo(), TextoPdf.NEGRITA), TextoPdf.NEGRITA, 15,
                ancho, 3)) {
            y -= 19;
            escribirEn(linea, TextoPdf.NEGRITA, 15, MARGEN, y);
        }
        y -= 8;
        for (Bloque bloque : datos.bloques()) {
            switch (bloque) {
                case Seccion s -> seccion(s.texto());
                case Datos d -> datos(d.datos());
                case Numerada n -> numerada(n.elementos());
                case Html h -> html(h.html());
                case Texto t -> parrafo(List.of(new HtmlPdf.Trozo(t.texto(), false, false, false, false)), MARGEN,
                        ancho, TAMANO, INTERLINEA);
                case Firmas f -> firmas(f.cargos());
            }
        }
        lienzo.close();
        pies(datos.pie(), datos.formatoPagina(), datos.marcaAgua());
    }

    // --- Bloques ---------------------------------------------------------------------------------

    /** Dibujado como cuadros (no como imagen) para que salga nítido a cualquier resolución; deja 6 mm libres. */
    private void codigo(CodigoQr codigo) throws IOException {
        float aire = 6 * TextoPdf.MM;
        float lado = codigo.ladoMm() * TextoPdf.MM;
        y -= 9;
        escribirEn(TextoPdf.limpio(codigo.encima(), TextoPdf.NEGRITA), TextoPdf.NEGRITA, 9, MARGEN, y);
        y -= aire;
        float modulo = lado / codigo.modulos().length;
        for (int fila = 0; fila < codigo.modulos().length; fila++) {
            for (int columna = 0; columna < codigo.modulos()[fila].length; columna++) {
                if (codigo.modulos()[fila][columna]) {
                    lienzo.addRect(MARGEN + columna * modulo, y - (fila + 1) * modulo, modulo, modulo);
                }
            }
        }
        lienzo.fill();
        y -= lado + aire + 3;
        escribirEn(TextoPdf.limpio(codigo.debajo(), TextoPdf.NORMAL), TextoPdf.NORMAL, 9, MARGEN, y);
        y -= 16;
    }

    private void membrete(Membrete membrete) throws IOException {
        float alto = 16 * TextoPdf.MM;
        float x = MARGEN;
        PDImageXObject logo = logo(membrete.logo());
        if (logo != null) {
            float escala = Math.min(alto / logo.getHeight(), 40 * TextoPdf.MM / logo.getWidth());
            float w = logo.getWidth() * escala;
            float h = logo.getHeight() * escala;
            lienzo.drawImage(logo, MARGEN, y - h, w, h);
            x = MARGEN + w + 4 * TextoPdf.MM;
        }
        float disponible = FORMATO.getWidth() - MARGEN - x;
        float base = y;
        for (String linea : TextoPdf.lineas(TextoPdf.limpio(membrete.entidad(), TextoPdf.NEGRITA), TextoPdf.NEGRITA, 13,
                disponible, 2)) {
            base -= 16;
            escribirEn(linea, TextoPdf.NEGRITA, 13, x, base);
        }
        for (String linea : TextoPdf.lineas(TextoPdf.limpio(membrete.detalle(), TextoPdf.NORMAL), TextoPdf.NORMAL, 9,
                disponible, 2)) {
            base -= 12;
            escribirEn(linea, TextoPdf.NORMAL, 9, x, base);
        }
        y = Math.min(base, logo == null ? base : y - alto) - 6;
        lienzo.setLineWidth(0.6f);
        lienzo.moveTo(MARGEN, y);
        lienzo.lineTo(FORMATO.getWidth() - MARGEN, y);
        lienzo.stroke();
    }

    private PDImageXObject logo(byte[] contenido) {
        if (contenido == null || contenido.length == 0) {
            return null;
        }
        try {
            return PDImageXObject.createFromByteArray(documento, contenido, "logotipo");
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private void seccion(String texto) throws IOException {
        sitio(INTERLINEA * 3);
        y -= 8;
        parrafo(List.of(new HtmlPdf.Trozo(texto, true, false, false, false)), MARGEN, ancho, 12, 16);
        y -= 2;
    }

    private void datos(List<Dato> datos) throws IOException {
        float columna = 42 * TextoPdf.MM;
        for (Dato dato : datos) {
            if (dato.valor() == null || dato.valor().isBlank()) {
                continue;
            }
            List<String> etiqueta = TextoPdf.lineas(TextoPdf.limpio(dato.etiqueta(), TextoPdf.NEGRITA), TextoPdf.NEGRITA,
                    TAMANO, columna - 6, 2);
            List<String> valor = TextoPdf.lineas(TextoPdf.limpio(dato.valor(), TextoPdf.NORMAL), TextoPdf.NORMAL, TAMANO,
                    ancho - columna, 40);
            int filas = Math.max(etiqueta.size(), valor.size());
            for (int i = 0; i < filas; i++) {
                sitio(INTERLINEA);
                y -= INTERLINEA;
                if (i < etiqueta.size()) {
                    escribirEn(etiqueta.get(i), TextoPdf.NEGRITA, TAMANO, MARGEN, y);
                }
                if (i < valor.size()) {
                    escribirEn(valor.get(i), TextoPdf.NORMAL, TAMANO, MARGEN + columna, y);
                }
            }
        }
    }

    private void numerada(List<String> elementos) throws IOException {
        for (int i = 0; i < elementos.size(); i++) {
            vineta((i + 1) + ".", MARGEN + SANGRIA);
            parrafo(List.of(new HtmlPdf.Trozo(elementos.get(i), false, false, false, false)), MARGEN + SANGRIA,
                    ancho - SANGRIA, TAMANO, INTERLINEA);
            y -= 2;
        }
    }

    private void html(String html) throws IOException {
        for (HtmlPdf.Parrafo p : HtmlPdf.parrafos(html)) {
            switch (p.tipo()) {
                case SUBTITULO -> {
                    sitio(INTERLINEA * 3);
                    y -= 6;
                    parrafo(p.trozos(), MARGEN, ancho, 11.5f, 15);
                    y -= 2;
                }
                case ELEMENTO -> {
                    float x = MARGEN + SANGRIA * p.nivel();
                    if (!p.vineta().isEmpty()) {
                        vineta(p.vineta(), x);
                    }
                    parrafo(p.trozos(), x, ancho - SANGRIA * p.nivel(), TAMANO, INTERLINEA);
                    y -= 2;
                }
                case NORMAL -> {
                    parrafo(p.trozos(), MARGEN, ancho, TAMANO, INTERLINEA);
                    y -= 6;
                }
            }
        }
    }

    private void firmas(List<String> cargos) throws IOException {
        if (cargos.isEmpty()) {
            return;
        }
        float alto = 32 * TextoPdf.MM;
        sitio(alto);
        float columna = ancho / cargos.size();
        float linea = y - 22 * TextoPdf.MM;
        lienzo.setLineWidth(0.5f);
        for (int i = 0; i < cargos.size(); i++) {
            float x = MARGEN + columna * i + 8;
            float w = columna - 16;
            lienzo.moveTo(x, linea);
            lienzo.lineTo(x + w, linea);
            lienzo.stroke();
            float base = linea - 12;
            for (String texto : TextoPdf.lineas(TextoPdf.limpio(cargos.get(i), TextoPdf.NORMAL), TextoPdf.NORMAL, 9, w,
                    3)) {
                float anchoTexto = TextoPdf.ancho(texto, TextoPdf.NORMAL, 9);
                escribirEn(texto, TextoPdf.NORMAL, 9, x + (w - anchoTexto) / 2, base);
                base -= 11;
            }
        }
        y -= alto;
    }

    // --- Maquetación del texto con formato -------------------------------------------------------

    private record Palabra(String texto, PDFont fuente, boolean subrayado, boolean espacioAntes) {
    }

    /** Escribe un párrafo con formato partiendo por palabras; pasa de página si hace falta. */
    private void parrafo(List<HtmlPdf.Trozo> trozos, float x0, float maximo, float tamano, float interlinea)
            throws IOException {
        List<List<Palabra>> lineas = new ArrayList<>();
        List<Palabra> actual = new ArrayList<>();
        float ocupado = 0;
        boolean espacio = false;
        for (HtmlPdf.Trozo trozo : trozos) {
            if (trozo.salto()) {
                lineas.add(actual);
                actual = new ArrayList<>();
                ocupado = 0;
                espacio = false;
                continue;
            }
            PDFont fuente = fuente(trozo);
            StringBuilder palabra = new StringBuilder();
            String texto = trozo.texto() + "\u0000";
            for (int i = 0; i < texto.length(); i++) {
                char c = texto.charAt(i);
                boolean fin = c == ' ' || c == '\u0000';
                if (!fin) {
                    palabra.append(c);
                    continue;
                }
                if (!palabra.isEmpty()) {
                    for (String pieza : piezas(TextoPdf.limpio(palabra.toString(), fuente), fuente, tamano, maximo)) {
                        float w = TextoPdf.ancho(pieza, fuente, tamano);
                        float hueco = espacio && !actual.isEmpty() ? TextoPdf.ancho(" ", fuente, tamano) : 0;
                        if (!actual.isEmpty() && ocupado + hueco + w > maximo) {
                            lineas.add(actual);
                            actual = new ArrayList<>();
                            ocupado = 0;
                            hueco = 0;
                        }
                        actual.add(new Palabra(pieza, fuente, trozo.subrayado(), hueco > 0));
                        ocupado += hueco + w;
                        espacio = false;
                    }
                    palabra.setLength(0);
                }
                if (c == ' ') {
                    espacio = true;
                }
            }
        }
        if (!actual.isEmpty()) {
            lineas.add(actual);
        }
        for (List<Palabra> linea : lineas) {
            sitio(interlinea);
            y -= interlinea;
            float x = x0;
            for (Palabra p : linea) {
                if (p.espacioAntes()) {
                    float hueco = TextoPdf.ancho(" ", p.fuente(), tamano);
                    if (p.subrayado()) {
                        subrayar(x, hueco, tamano);
                    }
                    x += hueco;
                }
                escribirEn(p.texto(), p.fuente(), tamano, x, y);
                float w = TextoPdf.ancho(p.texto(), p.fuente(), tamano);
                if (p.subrayado()) {
                    subrayar(x, w, tamano);
                }
                x += w;
            }
        }
    }

    /** Una palabra más ancha que la línea se corta en trozos que caben. */
    private static List<String> piezas(String palabra, PDFont fuente, float tamano, float maximo) {
        List<String> piezas = new ArrayList<>();
        String resto = palabra;
        while (resto.length() > 1 && TextoPdf.ancho(resto, fuente, tamano) > maximo) {
            int corte = resto.length() - 1;
            while (corte > 1 && TextoPdf.ancho(resto.substring(0, corte), fuente, tamano) > maximo) {
                corte--;
            }
            piezas.add(resto.substring(0, corte));
            resto = resto.substring(corte);
        }
        if (!resto.isEmpty()) {
            piezas.add(resto);
        }
        return piezas;
    }

    private static PDFont fuente(HtmlPdf.Trozo trozo) {
        if (trozo.negrita() && trozo.cursiva()) {
            return NEGRITA_CURSIVA;
        }
        if (trozo.negrita()) {
            return TextoPdf.NEGRITA;
        }
        return trozo.cursiva() ? CURSIVA : TextoPdf.NORMAL;
    }

    private void subrayar(float x, float w, float tamano) throws IOException {
        lienzo.setLineWidth(0.5f);
        lienzo.moveTo(x, y - tamano * 0.15f);
        lienzo.lineTo(x + w, y - tamano * 0.15f);
        lienzo.stroke();
    }

    private void vineta(String texto, float x) throws IOException {
        sitio(INTERLINEA);
        String limpio = TextoPdf.limpio(texto, TextoPdf.NORMAL);
        float w = TextoPdf.ancho(limpio, TextoPdf.NORMAL, TAMANO);
        escribirEn(limpio, TextoPdf.NORMAL, TAMANO, x - w - 4, y - INTERLINEA);
    }

    // --- Páginas ---------------------------------------------------------------------------------

    /** Pasa de página si no caben {@code alto} puntos más. */
    private void sitio(float alto) throws IOException {
        if (y - alto < FONDO) {
            nuevaPagina();
        }
    }

    private void escribirEn(String texto, PDFont fuente, float tamano, float x, float base) throws IOException {
        if (texto.isEmpty()) {
            return;
        }
        lienzo.beginText();
        lienzo.setFont(fuente, tamano);
        lienzo.newLineAtOffset(x, base);
        lienzo.showText(texto);
        lienzo.endText();
    }

    private void nuevaPagina() throws IOException {
        if (lienzo != null) {
            lienzo.close();
        }
        PDPage pagina = new PDPage(FORMATO);
        documento.addPage(pagina);
        lienzo = new PDPageContentStream(documento, pagina);
        y = FORMATO.getHeight() - MARGEN;
    }

    private void pies(String pie, String formatoPagina, String marcaAgua) throws IOException {
        int total = documento.getNumberOfPages();
        String izquierda = pie == null ? "" : TextoPdf.limpio(pie, TextoPdf.NORMAL);
        for (int i = 0; i < total; i++) {
            PDPage pagina = documento.getPage(i);
            try (PDPageContentStream capa = new PDPageContentStream(documento, pagina, AppendMode.APPEND, true, true)) {
                if (marcaAgua != null && !marcaAgua.isBlank()) {
                    marca(capa, TextoPdf.limpio(marcaAgua, TextoPdf.NEGRITA));
                }
                String derecha = TextoPdf.limpio(String.format(formatoPagina, i + 1, total), TextoPdf.NORMAL);
                float anchoDerecha = TextoPdf.ancho(derecha, TextoPdf.NORMAL, 8);
                capa.setNonStrokingColor(0.3f, 0.3f, 0.3f);
                if (!izquierda.isEmpty()) {
                    List<String> lineas = TextoPdf.lineas(izquierda, TextoPdf.NORMAL, 8, ancho - anchoDerecha - 20, 1);
                    capa.beginText();
                    capa.setFont(TextoPdf.NORMAL, 8);
                    capa.newLineAtOffset(MARGEN, MARGEN / 2);
                    capa.showText(lineas.get(0));
                    capa.endText();
                }
                capa.beginText();
                capa.setFont(TextoPdf.NORMAL, 8);
                capa.newLineAtOffset(FORMATO.getWidth() - MARGEN - anchoDerecha, MARGEN / 2);
                capa.showText(derecha);
                capa.endText();
            }
        }
    }

    private static void marca(PDPageContentStream capa, String texto) throws IOException {
        float tamano = 90;
        PDExtendedGraphicsState transparencia = new PDExtendedGraphicsState();
        transparencia.setNonStrokingAlphaConstant(0.12f);
        capa.saveGraphicsState();
        capa.setGraphicsStateParameters(transparencia);
        capa.setNonStrokingColor(0.5f, 0.5f, 0.5f);
        float w = TextoPdf.ancho(texto, TextoPdf.NEGRITA, tamano);
        double angulo = Math.toRadians(45);
        float cx = FORMATO.getWidth() / 2;
        float cy = FORMATO.getHeight() / 2;
        Matrix matriz = Matrix.getRotateInstance(angulo, cx, cy);
        matriz.translate(-w / 2, -tamano / 3);
        capa.beginText();
        capa.setFont(TextoPdf.NEGRITA, tamano);
        capa.setTextMatrix(matriz);
        capa.showText(texto);
        capa.endText();
        capa.restoreGraphicsState();
    }
}

package es.mananta.comun.ficheros;

import java.util.Set;

/**
 * Tipos de fichero que Mananta admite. Cada módulo elige un subconjunto en su
 * {@link PoliticaFicheros}. No hay HTML, SVG, XML ni ejecutables: no se guarda contenido activo.
 *
 * <p>El tipo se decide por el contenido (firma del fichero, ver {@link DetectorTipo}) y debe coincidir
 * con la extensión del nombre: un ejecutable renombrado a {@code .pdf} se rechaza.
 */
public enum TipoFichero {

    PDF("application/pdf", Set.of("pdf")),
    PNG("image/png", Set.of("png")),
    JPEG("image/jpeg", Set.of("jpg", "jpeg")),
    WEBP("image/webp", Set.of("webp")),
    DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document", Set.of("docx")),
    XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", Set.of("xlsx")),
    CSV("text/csv", Set.of("csv"));

    /** Imágenes que se pueden mostrar (logotipo, tablón). */
    public static final Set<TipoFichero> IMAGENES = Set.of(PNG, JPEG, WEBP);

    /** Documentos habituales de secretaría. */
    public static final Set<TipoFichero> DOCUMENTOS = Set.of(PDF, DOCX, XLSX, PNG, JPEG);

    private final String tipoMime;
    private final Set<String> extensiones;

    TipoFichero(String tipoMime, Set<String> extensiones) {
        this.tipoMime = tipoMime;
        this.extensiones = extensiones;
    }

    public String tipoMime() {
        return tipoMime;
    }

    public Set<String> extensiones() {
        return extensiones;
    }

    /** {@code true} si la extensión (sin punto, en minúsculas) corresponde a este tipo. */
    boolean admiteExtension(String extension) {
        return extensiones.contains(extension);
    }
}

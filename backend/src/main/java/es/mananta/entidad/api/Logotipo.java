package es.mananta.entidad.api;

import org.springframework.util.unit.DataSize;

import es.mananta.comun.ficheros.PoliticaFicheros;
import es.mananta.comun.ficheros.TipoFichero;

/** Logotipo de una entidad: lo suben el SuperAdmin (S08) y el Administrador (S10). */
public final class Logotipo {

    /** Imagen PNG, JPEG o WebP de 1 MB como mucho (sin SVG: puede llevar código). */
    public static final PoliticaFicheros POLITICA =
            new PoliticaFicheros("logotipo", DataSize.ofMegabytes(1), TipoFichero.IMAGENES);

    /** Ruta pública (para miembros de la entidad activa) del logotipo. */
    public static final String RUTA = "/api/entidad/logotipo";

    private Logotipo() {
    }
}

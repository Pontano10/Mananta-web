package es.mananta.comun.ficheros;

import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.util.unit.DataSize;

/**
 * Qué ficheros admite un módulo: tamaño máximo y tipos permitidos. Cada módulo declara las suyas como
 * constantes, por ejemplo:
 *
 * <pre>{@code
 * static final PoliticaFicheros LOGOTIPO =
 *         new PoliticaFicheros("logotipo", DataSize.ofMegabytes(1), TipoFichero.IMAGENES);
 * }</pre>
 *
 * El tamaño nunca supera el límite global {@code mananta.ficheros.tamano-maximo}.
 *
 * @param modulo identificador corto del módulo en minúsculas; forma parte de la clave en S3
 */
public record PoliticaFicheros(String modulo, DataSize tamanoMaximo, Set<TipoFichero> tipos) {

    private static final Pattern MODULO = Pattern.compile("^[a-z][a-z0-9-]{0,39}$");

    public PoliticaFicheros {
        Objects.requireNonNull(modulo, "modulo");
        Objects.requireNonNull(tamanoMaximo, "tamanoMaximo");
        if (!MODULO.matcher(modulo).matches()) {
            throw new IllegalArgumentException("Módulo no válido: " + modulo);
        }
        if (tamanoMaximo.toBytes() <= 0) {
            throw new IllegalArgumentException("El tamaño máximo debe ser positivo");
        }
        if (tipos == null || tipos.isEmpty()) {
            throw new IllegalArgumentException("Hay que indicar al menos un tipo de fichero");
        }
        tipos = Set.copyOf(tipos);
    }
}

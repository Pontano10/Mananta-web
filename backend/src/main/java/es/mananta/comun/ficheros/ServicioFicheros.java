package es.mananta.comun.ficheros;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;

/**
 * Ficheros de la entidad activa: subida validada, apertura, borrado y descarga directa temporal.
 *
 * <ul>
 *   <li>Todo pasa por la entidad activa ({@link ContextoEntidad}): un fichero de otra entidad, o de
 *       otro módulo, responde igual que uno inexistente ({@code 404 no_encontrado}).</li>
 *   <li>La subida se copia a un temporal mientras se calcula su SHA-256 y se corta al superar el
 *       límite; el tipo se decide por el contenido y debe coincidir con la extensión.</li>
 *   <li>El contenido va al {@link Almacen} con la clave {@code entidades/{entidad}/{modulo}/{uuid}},
 *       nunca con el nombre original.</li>
 * </ul>
 *
 * Los permisos del módulo (VER/EDITAR) los comprueba el endpoint que llama, como en cualquier otro
 * recurso.
 */
@Service
public class ServicioFicheros {

    private static final Logger LOG = LoggerFactory.getLogger(ServicioFicheros.class);
    private static final String RECURSO = "fichero";

    private final FicheroRepository ficheros;
    private final Almacen almacen;
    private final PropiedadesFicheros propiedades;
    private final Auditor auditor;

    ServicioFicheros(FicheroRepository ficheros, Almacen almacen, PropiedadesFicheros propiedades, Auditor auditor) {
        this.ficheros = ficheros;
        this.almacen = almacen;
        this.propiedades = propiedades;
        this.auditor = auditor;
    }

    /**
     * Guarda un fichero subido en la entidad activa.
     *
     * @throws ExcepcionNegocio {@code fichero_demasiado_grande} (413) si supera el límite del módulo o el
     *     global; {@code tipo_fichero_no_permitido} (422) si está vacío, su contenido no es de un tipo
     *     permitido para el módulo o no coincide con la extensión
     */
    public FicheroInfo guardar(PoliticaFicheros politica, String nombreOriginal, InputStream contenido) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        String nombre = NombreFichero.limpiar(nombreOriginal);
        if (nombre == null) {
            throw new ExcepcionNegocio(CodigoError.TIPO_FICHERO_NO_PERMITIDO, "El fichero no tiene un nombre válido.");
        }
        long limite = Math.min(politica.tamanoMaximo().toBytes(), propiedades.tamanoMaximo().toBytes());
        Path temporal = crearTemporal();
        try {
            String sha256 = copiarConLimite(contenido, temporal, limite);
            long tamano = Files.size(temporal);
            if (tamano == 0) {
                throw new ExcepcionNegocio(CodigoError.TIPO_FICHERO_NO_PERMITIDO, "El fichero está vacío.");
            }
            TipoFichero tipo = DetectorTipo.detectar(temporal, nombre)
                    .filter(politica.tipos()::contains)
                    .orElseThrow(() -> new ExcepcionNegocio(CodigoError.TIPO_FICHERO_NO_PERMITIDO));

            String clave = "entidades/" + entidad + "/" + politica.modulo() + "/" + UUID.randomUUID();
            almacen.guardar(clave, temporal, tamano, tipo.tipoMime());
            try {
                Fichero fichero = ficheros.save(new Fichero(politica.modulo(), clave, nombre, tipo.tipoMime(), tamano,
                        sha256, ContextoEntidad.usuario().orElse(null)));
                FicheroInfo info = fichero.info();
                borrarSiSeDeshace(clave);
                auditor.registrar("fichero.subir", RECURSO, info.id(),
                        Map.of("modulo", info.modulo(), "tipo", info.tipoMime(), "tamano", info.tamano()));
                return info;
            } catch (RuntimeException e) {
                borrarDelAlmacen(clave);
                throw e;
            }
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer el fichero subido", e);
        } finally {
            borrarTemporal(temporal);
        }
    }

    /**
     * Si la transacción de quien sube el fichero se deshace (un error posterior, una factura repetida), el objeto
     * del almacén se borra para que no quede huérfano.
     */
    private void borrarSiSeDeshace(String clave) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int estado) {
                if (estado == STATUS_ROLLED_BACK) {
                    borrarDelAlmacen(clave);
                }
            }
        });
    }

    /** Datos del fichero si es de la entidad activa y del módulo indicado. */
    @Transactional(readOnly = true)
    public Optional<FicheroInfo> buscar(PoliticaFicheros politica, UUID id) {
        return delModulo(politica, id).map(Fichero::info);
    }

    /** Abre el fichero para leerlo; {@code 404 no_encontrado} si no existe o no es de la entidad y módulo. */
    @Transactional
    public ContenidoFichero abrir(PoliticaFicheros politica, UUID id) {
        Fichero fichero = obligatorio(politica, id);
        auditor.registrar("fichero.descargar", RECURSO, fichero.getId(), Map.of("modulo", fichero.getModulo()));
        return new ContenidoFichero(fichero.info(), almacen.abrir(fichero.getClave()));
    }

    /**
     * Dirección firmada para descargar el fichero directamente del almacén, con vida corta (como mucho
     * {@code mananta.ficheros.vida-maxima-url}). Preferir la descarga a través del backend.
     */
    @Transactional
    public URI urlTemporal(PoliticaFicheros politica, UUID id, Duration vida) {
        if (vida.isNegative() || vida.isZero()) {
            throw new IllegalArgumentException("La vida de la dirección debe ser positiva");
        }
        Fichero fichero = obligatorio(politica, id);
        Duration acotada = vida.compareTo(propiedades.vidaMaximaUrl()) > 0 ? propiedades.vidaMaximaUrl() : vida;
        FicheroInfo info = fichero.info();
        auditor.registrar("fichero.enlace", RECURSO, info.id(),
                Map.of("modulo", info.modulo(), "vidaSegundos", acotada.toSeconds()));
        return almacen.urlTemporal(fichero.getClave(), acotada, info.nombre(), info.tipoMime());
    }

    /** Borra el registro y, al confirmar la transacción, el contenido del almacén. */
    @Transactional
    public void borrar(PoliticaFicheros politica, UUID id) {
        Fichero fichero = obligatorio(politica, id);
        ficheros.delete(fichero);
        auditor.registrar("fichero.borrar", RECURSO, fichero.getId(), Map.of("modulo", fichero.getModulo()));
        String clave = fichero.getClave();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                borrarDelAlmacen(clave);
            }
        });
    }

    /**
     * Fichero de la entidad activa, de cualquier módulo, listo para adjuntarlo a un correo. El correo
     * solo acepta adjuntos que el módulo que lo envía ya ha validado; la fuente abre el contenido cada
     * vez que se le pide (el transporte puede leerlo varias veces) sin volver a consultar la base.
     */
    @Transactional(readOnly = true)
    public Optional<FuenteAdjunto> paraAdjuntar(UUID id) {
        return ficheros.findById(id).map(f -> {
            String clave = f.getClave();
            return new FuenteAdjunto(f.info(), () -> almacen.abrir(clave));
        });
    }

    /** Fichero que se puede abrir tantas veces como haga falta. */
    public record FuenteAdjunto(FicheroInfo info, Supplier<InputStream> abrir) {
    }

    private Optional<Fichero> delModulo(PoliticaFicheros politica, UUID id) {
        return ficheros.findById(id).filter(f -> f.getModulo().equals(politica.modulo()));
    }

    private Fichero obligatorio(PoliticaFicheros politica, UUID id) {
        return delModulo(politica, id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    /** Copia como mucho {@code limite} bytes y devuelve el SHA-256 en hexadecimal. */
    private static String copiarConLimite(InputStream entrada, Path destino, long limite) throws IOException {
        MessageDigest resumen = sha256();
        try (InputStream origen = entrada;
                OutputStream salida = new DigestOutputStream(Files.newOutputStream(destino), resumen)) {
            byte[] bloque = new byte[64 * 1024];
            long total = 0;
            for (int leidos = origen.read(bloque); leidos >= 0; leidos = origen.read(bloque)) {
                total += leidos;
                if (total > limite) {
                    throw new ExcepcionNegocio(CodigoError.FICHERO_DEMASIADO_GRANDE);
                }
                salida.write(bloque, 0, leidos);
            }
        }
        return HexFormat.of().formatHex(resumen.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Path crearTemporal() {
        try {
            return Files.createTempFile("mananta-", ".subida");
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo crear el fichero temporal", e);
        }
    }

    private static void borrarTemporal(Path temporal) {
        try {
            Files.deleteIfExists(temporal);
        } catch (IOException e) {
            LOG.warn("No se pudo borrar un fichero temporal de subida", e);
        }
    }

    private void borrarDelAlmacen(String clave) {
        try {
            almacen.borrar(clave);
        } catch (RuntimeException e) {
            // Queda un objeto huérfano en el almacén, sin registro que lo referencie: no se puede descargar.
            LOG.warn("No se pudo borrar del almacén el contenido de un fichero (clave={})", clave, e);
        }
    }
}

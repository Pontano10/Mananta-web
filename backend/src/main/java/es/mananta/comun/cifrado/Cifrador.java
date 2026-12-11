package es.mananta.comun.cifrado;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.security.MessageDigest;
import java.util.NavigableMap;
import java.util.TreeMap;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Cifrado AES-256-GCM de datos sensibles (ADR-0006). Cada valor lleva un IV aleatorio y la versión de la
 * clave: {@code v{version}:{iv}:{cifrado}} (IV y cifrado en Base64; el cifrado incluye la etiqueta de
 * autenticación). La versión entra como dato autenticado, así que no se puede cambiar sin que falle.
 *
 * <p>Se cifra siempre con la clave activa y se descifra con la versión que indique el valor: para rotar,
 * se añade una versión nueva, se activa y los datos se re-cifran al guardarse (ARQUITECTURA §7).
 *
 * <p>Sin claves configuradas la aplicación arranca (desarrollo y pruebas sin datos sensibles), pero
 * cifrar o descifrar falla. En producción las variables son obligatorias.
 */
@Component
@EnableConfigurationProperties(PropiedadesCifrado.class)
public class Cifrador {

    private static final Logger LOG = LoggerFactory.getLogger(Cifrador.class);

    private static final String ALGORITMO = "AES/GCM/NoPadding";
    private static final int BYTES_CLAVE = 32;
    private static final int BYTES_IV = 12;
    private static final int BITS_ETIQUETA = 128;

    private final NavigableMap<Integer, SecretKey> claves;
    private final int activa;
    private final SecureRandom azar = new SecureRandom();

    public Cifrador(PropiedadesCifrado propiedades) {
        this.claves = leerClaves(propiedades.claves());
        if (claves.isEmpty()) {
            this.activa = 0;
            LOG.warn("Sin claves de cifrado (MANANTA_CLAVES_CIFRADO): no se pueden guardar datos sensibles");
        } else {
            this.activa = propiedades.claveActiva() != null
                    ? propiedades.claveActiva()
                    : claves.lastKey();
            if (!claves.containsKey(activa)) {
                throw new IllegalStateException(
                        "MANANTA_CLAVE_CIFRADO_ACTIVA indica la versión " + activa + ", que no está en MANANTA_CLAVES_CIFRADO");
            }
        }
    }

    /** Versión de clave con la que se cifra ahora. */
    public int versionActiva() {
        exigirClaves();
        return activa;
    }

    /** Cifra con la clave activa. {@code null} se guarda como {@code null}. */
    public String cifrar(String claro) {
        if (claro == null) {
            return null;
        }
        exigirClaves();
        byte[] iv = new byte[BYTES_IV];
        azar.nextBytes(iv);
        try {
            Cipher cifra = Cipher.getInstance(ALGORITMO);
            cifra.init(Cipher.ENCRYPT_MODE, claves.get(activa), new GCMParameterSpec(BITS_ETIQUETA, iv));
            cifra.updateAAD(datoAutenticado(activa));
            byte[] cifrado = cifra.doFinal(claro.getBytes(StandardCharsets.UTF_8));
            Base64.Encoder base64 = Base64.getEncoder().withoutPadding();
            return "v" + activa + ":" + base64.encodeToString(iv) + ":" + base64.encodeToString(cifrado);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo cifrar el valor", e);
        }
    }

    /** Descifra con la versión de clave que indica el propio valor. */
    public String descifrar(String guardado) {
        if (guardado == null) {
            return null;
        }
        exigirClaves();
        String[] partes = guardado.split(":", -1);
        if (partes.length != 3) {
            throw new IllegalStateException("Valor cifrado con formato desconocido");
        }
        int version = versionDe(guardado);
        SecretKey clave = claves.get(version);
        if (clave == null) {
            throw new IllegalStateException("Falta la clave de cifrado v" + version + " en MANANTA_CLAVES_CIFRADO");
        }
        try {
            Base64.Decoder base64 = Base64.getDecoder();
            Cipher cifra = Cipher.getInstance(ALGORITMO);
            cifra.init(Cipher.DECRYPT_MODE, clave, new GCMParameterSpec(BITS_ETIQUETA, base64.decode(partes[1])));
            cifra.updateAAD(datoAutenticado(version));
            return new String(cifra.doFinal(base64.decode(partes[2])), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            // Sin el valor ni la causa detallada en el mensaje: podría acabar en un log.
            throw new IllegalStateException("No se pudo descifrar un valor con la clave v" + version);
        }
    }

    /** Versión de clave de un valor guardado ({@code v2:…} → 2). */
    public static int versionDe(String guardado) {
        int separador = guardado.indexOf(':');
        if (!guardado.startsWith("v") || separador < 2) {
            throw new IllegalStateException("Valor cifrado sin versión de clave");
        }
        try {
            return Integer.parseInt(guardado.substring(1, separador));
        } catch (NumberFormatException e) {
            throw new IllegalStateException("Valor cifrado sin versión de clave");
        }
    }

    private void exigirClaves() {
        if (claves.isEmpty()) {
            throw new IllegalStateException("No hay claves de cifrado configuradas (MANANTA_CLAVES_CIFRADO)");
        }
    }

    private static byte[] datoAutenticado(int version) {
        return ("mananta:v" + version).getBytes(StandardCharsets.US_ASCII);
    }

    /** {@code 1:BASE64,2:BASE64} (se admite {@code v1:…}). Los mensajes de error nunca incluyen la clave. */
    static NavigableMap<Integer, SecretKey> leerClaves(String texto) {
        TreeMap<Integer, SecretKey> resultado = new TreeMap<>();
        if (texto == null || texto.isBlank()) {
            return resultado;
        }
        for (String entrada : texto.split(",")) {
            String limpia = entrada.strip();
            int separador = limpia.indexOf(':');
            if (separador < 1) {
                throw new IllegalStateException("MANANTA_CLAVES_CIFRADO: cada clave va como versión:Base64");
            }
            String textoVersion = limpia.substring(0, separador);
            if (textoVersion.startsWith("v")) {
                textoVersion = textoVersion.substring(1);
            }
            int version;
            byte[] bytes;
            try {
                version = Integer.parseInt(textoVersion);
                bytes = Base64.getDecoder().decode(limpia.substring(separador + 1).strip());
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("MANANTA_CLAVES_CIFRADO: versión o Base64 no válidos");
            }
            if (version < 1) {
                throw new IllegalStateException("MANANTA_CLAVES_CIFRADO: las versiones empiezan en 1");
            }
            if (bytes.length != BYTES_CLAVE) {
                throw new IllegalStateException(
                        "MANANTA_CLAVES_CIFRADO: la clave v" + version + " debe tener 32 bytes (AES-256)");
            }
            if (resultado.put(version, new SecretKeySpec(bytes, "AES")) != null) {
                throw new IllegalStateException("MANANTA_CLAVES_CIFRADO: la versión v" + version + " está repetida");
            }
        }
        return resultado;
    }

    /** Para comprobar que la clave de huella no reutiliza una de cifrado. */
    boolean usaClave(byte[] bytes) {
        return claves.values().stream().anyMatch(clave -> MessageDigest.isEqual(clave.getEncoded(), bytes));
    }
}

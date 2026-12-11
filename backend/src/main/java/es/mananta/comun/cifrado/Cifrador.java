package es.mananta.comun.cifrado;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * AES-256-GCM con IV aleatorio de 96 bits por valor (ADR-0006). Formato guardado:
 * {@code v{version}:{iv}:{cifrado}} en Base64 URL sin relleno; el cifrado incluye la etiqueta GCM, que
 * detecta cualquier manipulación.
 *
 * <p>Se cifra siempre con la clave activa y se descifra con la versión que indique el valor: así se
 * puede rotar la clave sin parar (ver ARQUITECTURA §7). Sin claves configuradas la aplicación arranca,
 * pero cifrar o descifrar falla; en {@code prod} faltar las variables impide arrancar.
 */
@Component
@EnableConfigurationProperties(PropiedadesCifrado.class)
public class Cifrador {

    private static final Pattern VERSION = Pattern.compile("^v[0-9]{1,4}$");
    private static final int BYTES_CLAVE = 32;
    private static final int BYTES_IV = 12;
    private static final int BITS_ETIQUETA = 128;
    private static final Base64.Encoder CODIFICADOR = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODIFICADOR = Base64.getUrlDecoder();

    private final Map<String, SecretKey> claves;
    private final String activa;
    private final SecureRandom aleatorio = new SecureRandom();

    Cifrador(PropiedadesCifrado propiedades) {
        this.claves = leerClaves(propiedades.claves());
        this.activa = StringUtils.hasText(propiedades.activa()) ? propiedades.activa().strip() : null;
        if (!claves.isEmpty() && (activa == null || !claves.containsKey(activa))) {
            throw new IllegalStateException(
                    "La clave de cifrado activa (MANANTA_CLAVE_CIFRADO_ACTIVA) no está entre MANANTA_CLAVES_CIFRADO");
        }
    }

    /** Cifra con la clave activa. {@code null} queda {@code null}. */
    public String cifrar(String texto) {
        if (texto == null) {
            return null;
        }
        if (activa == null) {
            throw new IllegalStateException("Faltan las claves de cifrado (MANANTA_CLAVES_CIFRADO)");
        }
        return cifrarCon(activa, texto);
    }

    /** Descifra un valor de cualquier versión de clave configurada. {@code null} queda {@code null}. */
    public String descifrar(String guardado) {
        if (guardado == null) {
            return null;
        }
        String[] partes = guardado.split(":", -1);
        if (partes.length != 3) {
            throw new IllegalStateException("Valor cifrado con formato desconocido");
        }
        SecretKey clave = claves.get(partes[0]);
        if (clave == null) {
            throw new IllegalStateException("Valor cifrado con una versión de clave no configurada: " + partes[0]);
        }
        try {
            Cipher cifra = Cipher.getInstance("AES/GCM/NoPadding");
            cifra.init(Cipher.DECRYPT_MODE, clave, new GCMParameterSpec(BITS_ETIQUETA, DECODIFICADOR.decode(partes[1])));
            cifra.updateAAD(partes[0].getBytes(StandardCharsets.US_ASCII));
            return new String(cifra.doFinal(DECODIFICADOR.decode(partes[2])), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("No se pudo descifrar un valor (clave incorrecta o dato manipulado)", e);
        }
    }

    /** Versión de clave con la que está cifrado un valor guardado. */
    public static String version(String guardado) {
        int dosPuntos = guardado.indexOf(':');
        return dosPuntos < 0 ? "" : guardado.substring(0, dosPuntos);
    }

    /** Versión activa (con la que se cifra). */
    public String versionActiva() {
        return activa;
    }

    /** Cifra con una versión concreta. Solo para pruebas de rotación. */
    String cifrarCon(String version, String texto) {
        SecretKey clave = claves.get(version);
        if (clave == null) {
            throw new IllegalArgumentException("Versión de clave no configurada: " + version);
        }
        try {
            byte[] iv = new byte[BYTES_IV];
            aleatorio.nextBytes(iv);
            Cipher cifra = Cipher.getInstance("AES/GCM/NoPadding");
            cifra.init(Cipher.ENCRYPT_MODE, clave, new GCMParameterSpec(BITS_ETIQUETA, iv));
            // La versión va como dato autenticado: no se puede cambiar el prefijo sin que falle.
            cifra.updateAAD(version.getBytes(StandardCharsets.US_ASCII));
            byte[] cifrado = cifra.doFinal(texto.getBytes(StandardCharsets.UTF_8));
            return version + ":" + CODIFICADOR.encodeToString(iv) + ":" + CODIFICADOR.encodeToString(cifrado);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo cifrar", e);
        }
    }

    private static Map<String, SecretKey> leerClaves(String configuradas) {
        Map<String, SecretKey> claves = new LinkedHashMap<>();
        if (!StringUtils.hasText(configuradas)) {
            return claves;
        }
        for (String entrada : configuradas.split(",")) {
            int igual = entrada.indexOf('=');
            String version = igual < 0 ? "" : entrada.substring(0, igual).strip();
            if (!VERSION.matcher(version).matches()) {
                throw new IllegalStateException("MANANTA_CLAVES_CIFRADO: cada clave va como vN=<Base64>");
            }
            claves.put(version, new SecretKeySpec(decodificarClave(entrada.substring(igual + 1).strip(),
                    "MANANTA_CLAVES_CIFRADO (" + version + ")"), "AES"));
        }
        return Map.copyOf(claves);
    }

    /** Clave de 256 bits en Base64 (estándar o URL). */
    static byte[] decodificarClave(String base64, String nombre) {
        byte[] clave;
        try {
            clave = Base64.getDecoder().decode(base64.replace('-', '+').replace('_', '/'));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(nombre + ": la clave no está en Base64", e);
        }
        if (clave.length != BYTES_CLAVE) {
            throw new IllegalStateException(nombre + ": la clave debe tener 32 bytes (256 bits)");
        }
        return clave;
    }
}

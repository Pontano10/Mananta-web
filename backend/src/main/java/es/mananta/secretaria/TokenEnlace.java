package es.mananta.secretaria;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * Token de un enlace de envío (S26): 256 bits aleatorios en Base64url sin relleno (43 caracteres). En la base
 * de datos solo se guarda su SHA-256; el token solo existe en el correo.
 */
final class TokenEnlace {

    private static final SecureRandom ALEATORIO = new SecureRandom();
    private static final Pattern FORMATO = Pattern.compile("^[A-Za-z0-9_-]{43}$");

    private TokenEnlace() {
    }

    static String nuevo() {
        byte[] bytes = new byte[32];
        ALEATORIO.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** {@code true} si tiene la forma de un token (no dice nada de si existe). */
    static boolean bienFormado(String token) {
        return token != null && FORMATO.matcher(token).matches();
    }

    static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}

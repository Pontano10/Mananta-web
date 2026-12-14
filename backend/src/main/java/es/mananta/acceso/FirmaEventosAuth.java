package es.mananta.acceso;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Firma de los avisos del webhook de auth-server ({@code docs/EVENTOS_DE_USUARIO.md} de auth-server):
 * cabecera {@code X-Auth-Signature: t=<segundos>,v1=<hex>[,v1=<hex>]} con
 * {@code v1 = HMAC-SHA256(secreto, t + "." + cuerpo)}. Vale con que coincida una de las {@code v1} (en
 * una rotación llegan dos) y {@code t} debe estar dentro de la ventana de 5 minutos.
 */
final class FirmaEventosAuth {

    /** Ventana de validez de {@code t}, en segundos. */
    static final long VENTANA = 300;

    private FirmaEventosAuth() {
    }

    /**
     * @param cabecera valor de {@code X-Auth-Signature}
     * @param cuerpo   cuerpo tal como llegó, antes de interpretarlo como JSON
     * @param secreto  secreto del webhook
     * @param ahora    instante actual en segundos
     */
    static boolean valida(String cabecera, byte[] cuerpo, String secreto, long ahora) {
        if (cabecera == null || cabecera.isBlank() || cuerpo == null || secreto == null || secreto.isBlank()) {
            return false;
        }
        long t = -1;
        List<String> firmas = new ArrayList<>();
        for (String parte : cabecera.split(",")) {
            String[] claveValor = parte.strip().split("=", 2);
            if (claveValor.length != 2) {
                return false;
            }
            if (claveValor[0].equals("t")) {
                try {
                    t = Long.parseLong(claveValor[1]);
                } catch (NumberFormatException e) {
                    return false;
                }
            } else if (claveValor[0].equals("v1")) {
                firmas.add(claveValor[1]);
            }
        }
        if (t < 0 || Math.abs(ahora - t) > VENTANA || firmas.isEmpty()) {
            return false;
        }
        byte[] esperada = firmar(secreto, t, cuerpo);
        for (String v1 : firmas) {
            byte[] recibida;
            try {
                recibida = HexFormat.of().parseHex(v1);
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (MessageDigest.isEqual(esperada, recibida)) {
                return true;
            }
        }
        return false;
    }

    /** {@code HMAC-SHA256(secreto, t + "." + cuerpo)}. */
    static byte[] firmar(String secreto, long t, byte[] cuerpo) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secreto.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((t + ".").getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(cuerpo);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC-SHA256 no disponible", e);
        }
    }
}

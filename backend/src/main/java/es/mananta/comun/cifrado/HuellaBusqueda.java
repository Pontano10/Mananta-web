package es.mananta.comun.cifrado;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

/**
 * Huella de búsqueda (ADR-0006): HMAC-SHA256 del valor normalizado con una clave propia
 * ({@code MANANTA_CLAVE_HUELLA}). Permite buscar un DNI exacto sin descifrar nada: se guarda la huella
 * junto al valor cifrado y se busca por huella. El mismo valor da siempre la misma huella; sin la clave
 * no se puede calcular.
 *
 * <p>La clave de huella no rota sin recalcular todas las huellas (exige una tarea de migración).
 */
@Component
public class HuellaBusqueda {

    private static final String ALGORITMO = "HmacSHA256";
    private static final int BYTES_MINIMOS = 32;

    private final SecretKeySpec clave;

    public HuellaBusqueda(PropiedadesCifrado propiedades, Cifrador cifrador) {
        String texto = propiedades.claveHuella();
        if (texto == null || texto.isBlank()) {
            this.clave = null;
            return;
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(texto.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("MANANTA_CLAVE_HUELLA no es Base64 válido");
        }
        if (bytes.length < BYTES_MINIMOS) {
            throw new IllegalStateException("MANANTA_CLAVE_HUELLA debe tener al menos 32 bytes");
        }
        if (cifrador.usaClave(bytes)) {
            throw new IllegalStateException("MANANTA_CLAVE_HUELLA debe ser distinta de las claves de cifrado");
        }
        this.clave = new SecretKeySpec(bytes, ALGORITMO);
    }

    /** Huella de un DNI, NIE o NIF: sin espacios, guiones ni puntos y en mayúsculas. */
    public String deDocumento(String documento) {
        return documento == null ? null : de(normalizarDocumento(documento));
    }

    /** Huella (64 caracteres hexadecimales) de un valor ya normalizado. */
    public String de(String normalizado) {
        if (normalizado == null) {
            return null;
        }
        if (clave == null) {
            throw new IllegalStateException("No hay clave de huella configurada (MANANTA_CLAVE_HUELLA)");
        }
        try {
            Mac mac = Mac.getInstance(ALGORITMO);
            mac.init(clave);
            return HexFormat.of().formatHex(mac.doFinal(normalizado.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo calcular la huella", e);
        }
    }

    /** {@code " 12.345.678-z "} → {@code "12345678Z"}. */
    public static String normalizarDocumento(String documento) {
        return documento.replaceAll("[^\\p{Alnum}]", "").toUpperCase(Locale.ROOT);
    }
}

package es.mananta.comun.cifrado;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.text.Normalizer;
import java.util.HexFormat;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Huella HMAC-SHA256 para buscar por un dato cifrado sin descifrarlo (ADR-0006): el mismo valor
 * normalizado da siempre la misma huella, y sin la clave no se puede calcular. Se guarda en una
 * columna aparte con índice (p. ej. {@code dni_huella}).
 *
 * <p>La clave de huellas no rota como las de cifrado: cambiarla exige recalcular todas las huellas.
 */
@Component
public class HuellaBusqueda {

    private final SecretKeySpec clave;

    HuellaBusqueda(PropiedadesCifrado propiedades) {
        this.clave = StringUtils.hasText(propiedades.claveHuella())
                ? new SecretKeySpec(Cifrador.decodificarClave(propiedades.claveHuella().strip(), "MANANTA_CLAVE_HUELLA"),
                        "HmacSHA256")
                : null;
    }

    /** Huella de un DNI, NIE o NIF: sin espacios, guiones ni puntos y en mayúsculas. */
    public String dni(String dni) {
        return dni == null ? null : huella("dni", normalizarDocumento(dni));
    }

    /**
     * Huella de un valor ya normalizado. El ámbito separa tipos de dato: el mismo texto en dos ámbitos
     * da huellas distintas.
     */
    public String huella(String ambito, String valorNormalizado) {
        if (clave == null) {
            throw new IllegalStateException("Falta la clave de huellas (MANANTA_CLAVE_HUELLA)");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(clave);
            mac.update(ambito.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) 0);
            return HexFormat.of().formatHex(mac.doFinal(valorNormalizado.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo calcular la huella", e);
        }
    }

    static String normalizarDocumento(String documento) {
        return Normalizer.normalize(documento, Normalizer.Form.NFKC)
                .replaceAll("[\\s.\\-]", "")
                .toUpperCase(Locale.ROOT);
    }
}

package es.mananta.comun.cifrado;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Claves del cifrado en columna (ADR-0006). Llegan por variables de entorno y nunca se registran.
 *
 * @param claves      versiones de clave AES-256 en Base64, {@code v1=…,v2=…}
 *                    ({@code MANANTA_CLAVES_CIFRADO})
 * @param activa      versión con la que se cifra al guardar, p. ej. {@code v2}
 *                    ({@code MANANTA_CLAVE_CIFRADO_ACTIVA})
 * @param claveHuella clave HMAC-SHA256 en Base64 para las huellas de búsqueda, distinta de las de cifrado
 *                    ({@code MANANTA_CLAVE_HUELLA})
 */
@ConfigurationProperties("mananta.cifrado")
public record PropiedadesCifrado(String claves, String activa, String claveHuella) {

    @Override
    public String toString() {
        return "PropiedadesCifrado[claves=***, activa=" + activa + ", claveHuella=***]";
    }
}

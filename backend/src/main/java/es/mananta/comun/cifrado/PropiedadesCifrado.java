package es.mananta.comun.cifrado;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Claves de cifrado y de huella (ADR-0006). Llegan siempre por variables de entorno; nunca se guardan
 * en la base de datos ni en Git.
 *
 * @param claves       {@code MANANTA_CLAVES_CIFRADO}: versiones y claves AES-256 en Base64, separadas por
 *                     comas: {@code 1:BASE64,2:BASE64}
 * @param claveActiva  {@code MANANTA_CLAVE_CIFRADO_ACTIVA}: versión con la que se cifra; si falta, la mayor
 * @param claveHuella  {@code MANANTA_CLAVE_HUELLA}: clave HMAC-SHA256 en Base64 (32 bytes o más), distinta
 *                     de las de cifrado
 */
@ConfigurationProperties("mananta.cifrado")
public record PropiedadesCifrado(String claves, Integer claveActiva, String claveHuella) {
}

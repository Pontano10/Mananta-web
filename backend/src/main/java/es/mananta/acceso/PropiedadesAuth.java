package es.mananta.acceso;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Conexión con auth-server como cliente OIDC confidencial (ADR-0002). Llegan por variables de entorno
 * ({@code MANANTA_AUTH_*}, ver {@code .env.example}).
 *
 * @param emisor         {@code issuer} de auth-server, p. ej. {@code https://id.example.org/auth-server}
 * @param clienteId      cliente web registrado en la aplicación {@code MANANTA} ({@code mananta-web})
 * @param clienteSecreto secreto del cliente; nunca se registra ni se devuelve
 */
@ConfigurationProperties("mananta.auth")
public record PropiedadesAuth(String emisor, String clienteId, String clienteSecreto) {

    @Override
    public String toString() {
        return "PropiedadesAuth[emisor=" + emisor + ", clienteId=" + clienteId + ", clienteSecreto=***]";
    }
}

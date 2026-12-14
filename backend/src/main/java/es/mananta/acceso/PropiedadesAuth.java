package es.mananta.acceso;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Conexión con auth-server como cliente OIDC confidencial (ADR-0002). Llegan por variables de entorno
 * ({@code MANANTA_AUTH_*}, ver {@code .env.example}).
 *
 * @param emisor         {@code issuer} de auth-server, p. ej. {@code https://id.example.org/auth-server}
 * @param clienteId      cliente web registrado en la aplicación {@code MANANTA} ({@code mananta-web})
 * @param clienteSecreto secreto del cliente; nunca se registra ni se devuelve
 * @param maquina        cliente de máquina para invitar y consultar personas (S09)
 * @param webhook        receptor de eventos de usuario de auth-server (S09)
 */
@ConfigurationProperties("mananta.auth")
public record PropiedadesAuth(String emisor, String clienteId, String clienteSecreto, Maquina maquina,
        Webhook webhook) {

    /** Código de la aplicación de Mananta en auth-server. */
    public static final String APLICACION = "MANANTA";

    public PropiedadesAuth {
        maquina = maquina == null ? new Maquina(null, null) : maquina;
        webhook = webhook == null ? new Webhook(null) : webhook;
    }

    /**
     * Cliente {@code client_credentials} de la API de máquina ({@code mananta-maquina}).
     *
     * @param clienteId      identificador del cliente
     * @param clienteSecreto secreto; nunca se registra ni se devuelve
     */
    public record Maquina(String clienteId, String clienteSecreto) {

        @Override
        public String toString() {
            return "Maquina[clienteId=" + clienteId + ", clienteSecreto=***]";
        }
    }

    /**
     * @param secreto secreto HMAC del webhook ({@code whsec_…}); sin él, el receptor rechaza todo
     */
    public record Webhook(String secreto) {

        @Override
        public String toString() {
            return "Webhook[secreto=***]";
        }
    }

    @Override
    public String toString() {
        return "PropiedadesAuth[emisor=" + emisor + ", clienteId=" + clienteId + ", clienteSecreto=***, maquina="
                + maquina + ", webhook=" + webhook + "]";
    }
}

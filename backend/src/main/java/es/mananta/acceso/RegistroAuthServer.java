package es.mananta.acceso;

import java.util.Set;

import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.ClientRegistrations;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Registro del cliente {@code auth} (auth-server). Se construye con el discovery del emisor la
 * <em>primera vez que se usa</em>, no al arrancar: así el backend arranca y sirve el resto aunque
 * auth-server esté caído, y lo vuelve a intentar en el siguiente login.
 */
@Component
public class RegistroAuthServer implements ClientRegistrationRepository {

    /** Identificador del registro: da nombre a {@code /oauth2/authorization/auth}. */
    public static final String ID = "auth";

    private static final Set<String> SCOPES = Set.of("openid", "profile", "email", "offline_access");

    private final PropiedadesAuth propiedades;
    private volatile ClientRegistration registro;

    public RegistroAuthServer(PropiedadesAuth propiedades) {
        this.propiedades = propiedades;
    }

    @Override
    public ClientRegistration findByRegistrationId(String id) {
        return ID.equals(id) ? registro() : null;
    }

    /** El registro, resolviendo el discovery si aún no se había hecho. */
    public ClientRegistration registro() {
        ClientRegistration actual = registro;
        if (actual == null) {
            synchronized (this) {
                if (registro == null) {
                    registro = construir();
                }
                actual = registro;
            }
        }
        return actual;
    }

    private ClientRegistration construir() {
        if (!StringUtils.hasText(propiedades.emisor())) {
            throw new IllegalStateException("Falta mananta.auth.emisor (MANANTA_AUTH_ISSUER)");
        }
        return ClientRegistrations.fromOidcIssuerLocation(propiedades.emisor())
                .registrationId(ID)
                .clientId(propiedades.clienteId())
                .clientSecret(propiedades.clienteSecreto())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope(SCOPES)
                // PKCE también con cliente confidencial (lo exige el registro de mananta-web).
                .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
                .build();
    }
}

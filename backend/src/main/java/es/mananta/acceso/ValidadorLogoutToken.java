package es.mananta.acceso;

import java.text.ParseException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.proc.DefaultJOSEObjectTypeVerifier;
import com.nimbusds.jwt.JWTParser;

/**
 * Valida un {@code logout_token} de Back-Channel Logout (OIDC Back-Channel Logout 1.0 §2.6): firma con
 * una clave publicada de auth-server, {@code typ=logout+jwt}, emisor, audiencia (nuestro cliente),
 * tiempos, evento de logout, {@code jti}, ausencia de {@code nonce} y {@code sub}.
 */
@Component
class ValidadorLogoutToken {

    static final String EVENTO = "http://schemas.openid.net/event/backchannel-logout";
    private static final JOSEObjectType TIPO = new JOSEObjectType("logout+jwt");

    private final RegistroAuthServer registro;
    private volatile JwtDecoder decodificador;

    ValidadorLogoutToken(RegistroAuthServer registro) {
        this.registro = registro;
    }

    /** El token validado, o {@link JwtException} si no es válido por cualquier motivo. */
    Jwt validar(String token) {
        Jwt jwt = decodificador().decode(token);
        // Spring rellena «iat» con exp - 1 s si falta; el estándar lo exige, así que se mira el original.
        if (!emitidoConIat(token)) {
            throw new BadJwtException("logout_token sin «iat»");
        }
        return jwt;
    }

    private static boolean emitidoConIat(String token) {
        try {
            return JWTParser.parse(token).getJWTClaimsSet().getIssueTime() != null;
        } catch (ParseException e) {
            return false;
        }
    }

    private JwtDecoder decodificador() {
        JwtDecoder actual = decodificador;
        if (actual == null) {
            synchronized (this) {
                if (decodificador == null) {
                    decodificador = construir(registro.registro());
                }
                actual = decodificador;
            }
        }
        return actual;
    }

    private static JwtDecoder construir(ClientRegistration cliente) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(cliente.getProviderDetails().getJwkSetUri())
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .validateType(false)
                .jwtProcessorCustomizer(procesador ->
                        procesador.setJWSTypeVerifier(new DefaultJOSEObjectTypeVerifier<>(TIPO)))
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(List.of(
                new JwtTimestampValidator(Duration.ofSeconds(60)),
                new JwtIssuerValidator(cliente.getProviderDetails().getIssuerUri()),
                exigir("aud", jwt -> jwt.getAudience() != null && jwt.getAudience().contains(cliente.getClientId())),
                exigir("exp", jwt -> jwt.getExpiresAt() != null),
                exigir("jti", jwt -> jwt.getId() != null && !jwt.getId().isBlank()),
                exigir("sub", jwt -> jwt.getSubject() != null && !jwt.getSubject().isBlank()),
                exigir("nonce", jwt -> !jwt.hasClaim("nonce")),
                exigir("events", ValidadorLogoutToken::tieneEvento))));
        return decoder;
    }

    private static boolean tieneEvento(Jwt jwt) {
        Object eventos = jwt.getClaims().get("events");
        return eventos instanceof Map<?, ?> mapa && mapa.containsKey(EVENTO);
    }

    private static OAuth2TokenValidator<Jwt> exigir(String claim, Predicate<Jwt> condicion) {
        OAuth2Error error = new OAuth2Error("invalid_request", "logout_token con «" + claim + "» no válido", null);
        return jwt -> condicion.test(jwt)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(error);
    }
}

package es.mananta;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.util.JSONObjectUtils;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Servidor OIDC mínimo para las pruebas, con el contrato de auth-server que usa Mananta: discovery,
 * JWKS, token (código + PKCE S256 con {@code client_secret_basic}), UserInfo (con {@code roles}) y
 * {@code end_session_endpoint}. También firma {@code logout_token} de Back-Channel Logout.
 */
public final class ServidorOidcSimulado {

    public static final String CLIENTE = "mananta-web";
    /** Se genera en cada ejecución: no hay ningún secreto fijo en el código. */
    public static final String SECRETO = UUID.randomUUID().toString();

    /** Una persona de auth-server. {@code sid} identifica su sesión en auth-server. */
    public record Persona(String sub, String email, String nombre, List<String> roles, String sid) {

        public static Persona nueva(String nombre, String... roles) {
            String sub = UUID.randomUUID().toString();
            return new Persona(sub, "p-" + sub.substring(0, 8) + "@example.test", nombre, List.of(roles),
                    UUID.randomUUID().toString());
        }

        public Persona conOtraSesion() {
            return new Persona(sub, email, nombre, roles, UUID.randomUUID().toString());
        }

        public Persona conNombre(String otro) {
            return new Persona(sub, email, otro, roles, sid);
        }
    }

    /** Lo que se pide al canjear un código: la persona y los datos de la petición de autorización. */
    private record Codigo(Persona persona, String nonce, String retoPkce) {
    }

    private final HttpServer servidor;
    private final RSAKey clave;
    private final String emisor;
    private final Map<String, Codigo> codigos = new ConcurrentHashMap<>();
    private final Map<String, Persona> accesos = new ConcurrentHashMap<>();
    /** Tokens emitidos en el último canje, para comprobar que nunca llegan al navegador. */
    private final List<String> emitidos = new java.util.concurrent.CopyOnWriteArrayList<>();

    public ServidorOidcSimulado() {
        try {
            clave = new RSAKeyGenerator(2048).keyID("clave-1").generate();
            servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        emisor = "http://127.0.0.1:" + servidor.getAddress().getPort() + "/auth-server";
        servidor.createContext("/auth-server/.well-known/openid-configuration", this::discovery);
        servidor.createContext("/auth-server/jwks", this::jwks);
        servidor.createContext("/auth-server/token", this::token);
        servidor.createContext("/auth-server/userinfo", this::userinfo);
        servidor.start();
    }

    public String emisor() {
        return emisor;
    }

    public List<String> tokensEmitidos() {
        return List.copyOf(emitidos);
    }

    /** Simula que la persona entra en auth-server: devuelve el código para el callback. */
    public String autorizar(Persona persona, String nonce, String retoPkce) {
        String codigo = UUID.randomUUID().toString();
        codigos.put(codigo, new Codigo(persona, nonce, retoPkce));
        return codigo;
    }

    /** Un logout token válido para la persona y su sesión. */
    public String logoutToken(Persona persona) {
        return logoutToken(persona, claims -> { }, clave, "logout+jwt");
    }

    /** Un logout token con los claims retocados (para probar los rechazos). */
    public String logoutToken(Persona persona, Consumer<JWTClaimsSet.Builder> ajuste) {
        return logoutToken(persona, ajuste, clave, "logout+jwt");
    }

    /** Un logout token firmado con otra clave o con otro {@code typ} ({@code firma} nula: la buena). */
    public String logoutToken(Persona persona, Consumer<JWTClaimsSet.Builder> ajuste, RSAKey firma, String tipo) {
        RSAKey clavePara = firma == null ? clave : firma;
        Instant ahora = Instant.now();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(emisor)
                .audience(CLIENTE)
                .subject(persona.sub())
                .claim("sid", persona.sid())
                .issueTime(Date.from(ahora))
                .expirationTime(Date.from(ahora.plusSeconds(120)))
                .jwtID(UUID.randomUUID().toString())
                .claim("events", Map.of("http://schemas.openid.net/event/backchannel-logout", Map.of()));
        ajuste.accept(claims);
        return firmar(claims.build(), clavePara, tipo);
    }

    public static RSAKey otraClave() {
        try {
            return new RSAKeyGenerator(2048).keyID("clave-1").generate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String firmar(JWTClaimsSet claims, RSAKey firma, String tipo) {
        try {
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(firma.getKeyID()).type(new JOSEObjectType(tipo)).build(),
                    claims);
            jwt.sign(new RSASSASigner(firma));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void discovery(HttpExchange intercambio) throws IOException {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("issuer", emisor);
        doc.put("authorization_endpoint", emisor + "/authorize");
        doc.put("token_endpoint", emisor + "/token");
        doc.put("userinfo_endpoint", emisor + "/userinfo");
        doc.put("jwks_uri", emisor + "/jwks");
        doc.put("end_session_endpoint", emisor + "/logout");
        doc.put("response_types_supported", List.of("code"));
        doc.put("subject_types_supported", List.of("public"));
        doc.put("id_token_signing_alg_values_supported", List.of("RS256"));
        doc.put("code_challenge_methods_supported", List.of("S256"));
        doc.put("token_endpoint_auth_methods_supported", List.of("client_secret_basic"));
        doc.put("backchannel_logout_supported", true);
        doc.put("backchannel_logout_session_supported", true);
        responder(intercambio, 200, doc);
    }

    private void jwks(HttpExchange intercambio) throws IOException {
        responder(intercambio, 200, new JWKSet(clave.toPublicJWK()).toJSONObject());
    }

    private void token(HttpExchange intercambio) throws IOException {
        Map<String, String> form = formulario(intercambio);
        String basica = "Basic " + Base64.getEncoder().encodeToString(
                (CLIENTE + ":" + SECRETO).getBytes(StandardCharsets.UTF_8));
        if (!basica.equals(intercambio.getRequestHeaders().getFirst("Authorization"))) {
            responder(intercambio, 401, Map.of("error", "invalid_client"));
            return;
        }
        Codigo codigo = codigos.remove(form.getOrDefault("code", ""));
        if (codigo == null || !"authorization_code".equals(form.get("grant_type"))
                || !retoDe(form.getOrDefault("code_verifier", "")).equals(codigo.retoPkce())) {
            responder(intercambio, 400, Map.of("error", "invalid_grant"));
            return;
        }
        Persona persona = codigo.persona();
        Instant ahora = Instant.now();
        String idToken = firmar(new JWTClaimsSet.Builder()
                .issuer(emisor)
                .audience(CLIENTE)
                .subject(persona.sub())
                .claim("sid", persona.sid())
                .claim("nonce", codigo.nonce())
                .issueTime(Date.from(ahora))
                .expirationTime(Date.from(ahora.plusSeconds(300)))
                .build(), clave, "JWT");
        String acceso = "acceso-" + UUID.randomUUID();
        String refresco = "refresco-" + UUID.randomUUID();
        accesos.put(acceso, persona);
        emitidos.clear();
        emitidos.addAll(List.of(idToken, acceso, refresco));
        Map<String, Object> respuesta = new HashMap<>();
        respuesta.put("access_token", acceso);
        respuesta.put("token_type", "Bearer");
        respuesta.put("expires_in", 300);
        respuesta.put("refresh_token", refresco);
        respuesta.put("id_token", idToken);
        respuesta.put("scope", "openid profile email offline_access");
        responder(intercambio, 200, respuesta);
    }

    private void userinfo(HttpExchange intercambio) throws IOException {
        String cabecera = intercambio.getRequestHeaders().getFirst("Authorization");
        Persona persona = cabecera == null ? null : accesos.get(cabecera.replaceFirst("^Bearer ", ""));
        if (persona == null) {
            responder(intercambio, 401, Map.of("error", "invalid_token"));
            return;
        }
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("sub", persona.sub());
        datos.put("email", persona.email());
        datos.put("email_verified", true);
        datos.put("name", persona.nombre());
        datos.put("roles", persona.roles().stream().map(r -> "ROLE_MANANTA_" + r).toList());
        responder(intercambio, 200, datos);
    }

    private static String retoDe(String verificador) {
        try {
            byte[] resumen = MessageDigest.getInstance("SHA-256").digest(verificador.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(resumen);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, String> formulario(HttpExchange intercambio) throws IOException {
        String cuerpo = new String(intercambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> valores = new HashMap<>();
        for (String par : cuerpo.split("&")) {
            int igual = par.indexOf('=');
            if (igual > 0) {
                valores.put(URLDecoder.decode(par.substring(0, igual), StandardCharsets.UTF_8),
                        URLDecoder.decode(par.substring(igual + 1), StandardCharsets.UTF_8));
            }
        }
        return valores;
    }

    private static void responder(HttpExchange intercambio, int estado, Map<String, ?> cuerpo) throws IOException {
        byte[] bytes = JSONObjectUtils.toJSONString(cuerpo).getBytes(StandardCharsets.UTF_8);
        intercambio.getResponseHeaders().set("Content-Type", "application/json");
        intercambio.sendResponseHeaders(estado, bytes.length);
        try (OutputStream salida = intercambio.getResponseBody()) {
            salida.write(bytes);
        }
    }
}

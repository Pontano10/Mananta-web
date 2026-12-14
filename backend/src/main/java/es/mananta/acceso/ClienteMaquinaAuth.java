package es.mananta.acceso;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriUtils;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cliente de la API de administración por máquina de auth-server ({@code /provision/apps/MANANTA/**})
 * con el cliente confidencial {@code mananta-maquina} y {@code client_credentials}.
 *
 * <p>Pide un token por scope con la audiencia {@code auth-server-machine:MANANTA} y lo reutiliza hasta
 * poco antes de que caduque. Cualquier respuesta que no sea {@code 2xx}, o un fallo de red, se lanza como
 * {@link ErrorAuthServer} con el código estable de auth-server.
 *
 * <p>Hace lo mismo que {@code MachineAdminClient} de {@code auth-rs-lib}, que todavía no está publicado
 * en Maven Central (la 0.2.0 no lo trae). Cuando se publique, se sustituye sin cambiar a quien lo usa.
 */
@Component
class ClienteMaquinaAuth {

    static final String SCOPE_INVITAR = "users.invite";
    static final String SCOPE_LEER = "users.read";

    /** Margen para renovar el token antes de que caduque. */
    private static final Duration MARGEN = Duration.ofSeconds(30);

    private static final Logger LOG = LoggerFactory.getLogger(ClienteMaquinaAuth.class);

    private final PropiedadesAuth propiedades;
    private final JsonMapper json;
    private final RestClient http;
    private final Map<String, Token> tokens = new ConcurrentHashMap<>();

    private record Token(String valor, Instant caduca) {
    }

    /** Persona de la aplicación, tal como la devuelve la API ({@code GET …/users/{id}}). */
    record PersonaAuth(String sub, String email) {
    }

    ClienteMaquinaAuth(PropiedadesAuth propiedades, JsonMapper json) {
        this.propiedades = propiedades;
        this.json = json;
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build());
        fabrica.setReadTimeout(Duration.ofSeconds(15));
        this.http = RestClient.builder().requestFactory(fabrica).build();
    }

    /**
     * Invita a la persona a la aplicación {@code MANANTA} con el rol {@code hermano} y
     * {@code allowExisting} (la respuesta es igual tenga o no cuenta). Devuelve el {@code id} de la
     * invitación.
     */
    String invitar(String email, String nombre) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("email", email);
        // Nunca un rol de administración: los perfiles de cada entidad viven en Mananta.
        cuerpo.put("role", InvitacionService.ROL_AUTH);
        cuerpo.put("allowExisting", true);
        if (StringUtils.hasText(nombre)) {
            cuerpo.put("displayName", nombre);
        }
        JsonNode respuesta = llamar("POST", "/invitations", SCOPE_INVITAR, json.writeValueAsString(cuerpo));
        JsonNode id = respuesta == null ? null : respuesta.get("id");
        if (id == null || id.isNull() || !StringUtils.hasText(id.asString())) {
            throw new ErrorAuthServer(502, "respuesta_sin_id", null);
        }
        return id.asString();
    }

    /** Anula una invitación pendiente ({@code 404 invitation_not_found} si ya no lo está). */
    void anular(String invitacionId) {
        llamar("DELETE", "/invitations/" + UriUtils.encodePathSegment(invitacionId, StandardCharsets.UTF_8),
                SCOPE_INVITAR, null);
    }

    /** Datos de una persona de la aplicación por su {@code sub}. */
    PersonaAuth persona(String sub) {
        JsonNode respuesta = llamar("GET", "/users/" + UriUtils.encodePathSegment(sub, StandardCharsets.UTF_8),
                SCOPE_LEER, null);
        JsonNode email = respuesta == null ? null : respuesta.get("email");
        return new PersonaAuth(sub, email == null || email.isNull() ? null : email.asString());
    }

    private JsonNode llamar(String metodo, String ruta, String scope, String cuerpo) {
        URI uri = URI.create(emisor() + "/provision/apps/" + PropiedadesAuth.APLICACION + ruta);
        try {
            HttpMethod verbo = HttpMethod.valueOf(metodo);
            String token = token(scope);
            RestClient.RequestBodySpec peticion = http.method(verbo)
                    .uri(uri)
                    .headers(cabeceras -> {
                        cabeceras.setBearerAuth(token);
                        cabeceras.setAccept(List.of(MediaType.APPLICATION_JSON));
                    });
            if (verbo != HttpMethod.GET) {
                // auth-server exige JSON en las escrituras aunque no lleven cuerpo.
                peticion.contentType(MediaType.APPLICATION_JSON).body(cuerpo == null ? "" : cuerpo);
            }
            return peticion.exchange((solicitud, respuesta) -> {
                        String texto = new String(respuesta.getBody().readAllBytes(), StandardCharsets.UTF_8);
                        if (respuesta.getStatusCode().is2xxSuccessful()) {
                            return texto.isBlank() ? null : json.readTree(texto);
                        }
                        if (respuesta.getStatusCode().value() == 401) {
                            // Token revocado o caducado antes de tiempo: se pedirá otro.
                            tokens.remove(scope);
                        }
                        throw error(respuesta.getStatusCode(), respuesta.getHeaders(), texto);
                    });
        } catch (ResourceAccessException e) {
            LOG.warn("auth-server no responde ({} {}): {}", metodo, rutaParaLog(ruta), e.getClass().getSimpleName());
            throw ErrorAuthServer.deRed(e);
        }
    }

    private String token(String scope) {
        Token actual = tokens.get(scope);
        if (actual != null && Instant.now().isBefore(actual.caduca().minus(MARGEN))) {
            return actual.valor();
        }
        Token nuevo = pedirToken(scope);
        tokens.put(scope, nuevo);
        return nuevo.valor();
    }

    private Token pedirToken(String scope) {
        PropiedadesAuth.Maquina maquina = propiedades.maquina();
        if (!StringUtils.hasText(maquina.clienteId()) || !StringUtils.hasText(maquina.clienteSecreto())) {
            throw new ErrorAuthServer(0, "maquina_sin_configurar", null);
        }
        MultiValueMap<String, String> formulario = new LinkedMultiValueMap<>();
        formulario.add("grant_type", "client_credentials");
        formulario.add("scope", scope);
        formulario.add("resource", "auth-server-machine:" + PropiedadesAuth.APLICACION);
        try {
            return http.post()
                    .uri(URI.create(emisor() + "/token"))
                    .headers(cabeceras -> cabeceras.setBasicAuth(
                            UriUtils.encode(maquina.clienteId(), StandardCharsets.UTF_8),
                            UriUtils.encode(maquina.clienteSecreto(), StandardCharsets.UTF_8)))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(formulario)
                    .exchange((peticion, respuesta) -> {
                        String texto = new String(respuesta.getBody().readAllBytes(), StandardCharsets.UTF_8);
                        if (!respuesta.getStatusCode().is2xxSuccessful()) {
                            LOG.warn("auth-server no dio token de máquina (estado {})", respuesta.getStatusCode().value());
                            throw error(respuesta.getStatusCode(), respuesta.getHeaders(), texto);
                        }
                        JsonNode cuerpo = json.readTree(texto);
                        long segundos = cuerpo.has("expires_in") ? cuerpo.get("expires_in").asLong() : 60;
                        return new Token(cuerpo.get("access_token").asString(), Instant.now().plusSeconds(segundos));
                    });
        } catch (ResourceAccessException e) {
            LOG.warn("auth-server no responde al pedir token: {}", e.getClass().getSimpleName());
            throw ErrorAuthServer.deRed(e);
        }
    }

    private ErrorAuthServer error(HttpStatusCode estado, HttpHeaders cabeceras, String texto) {
        String codigo = codigoDe(texto, estado);
        return new ErrorAuthServer(estado.value(), codigo, reintentarTras(cabeceras.getFirst(HttpHeaders.RETRY_AFTER)));
    }

    /** Código estable del cuerpo {@code {"error":"…"}}; si no lo hay, el estado HTTP. */
    private String codigoDe(String texto, HttpStatusCode estado) {
        try {
            JsonNode cuerpo = json.readTree(texto);
            JsonNode error = cuerpo == null ? null : cuerpo.get("error");
            if (error != null && error.isString() && error.asString().matches("[a-z0-9_]{1,60}")) {
                return error.asString();
            }
        } catch (RuntimeException e) {
            // Cuerpo que no es JSON: se usa el estado.
        }
        return "http_" + estado.value();
    }

    static Duration reintentarTras(String cabecera) {
        if (cabecera == null) {
            return null;
        }
        try {
            long segundos = Long.parseLong(cabecera.strip());
            return segundos >= 0 ? Duration.ofSeconds(Math.min(segundos, 3600)) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String emisor() {
        String emisor = propiedades.emisor();
        if (!StringUtils.hasText(emisor)) {
            throw new ErrorAuthServer(0, "maquina_sin_configurar", null);
        }
        return emisor.endsWith("/") ? emisor.substring(0, emisor.length() - 1) : emisor;
    }

    /** Ruta sin identificadores, para los logs. */
    private static String rutaParaLog(String ruta) {
        int barra = ruta.indexOf('/', 1);
        return barra < 0 ? ruta : ruta.substring(0, barra) + "/…";
    }
}

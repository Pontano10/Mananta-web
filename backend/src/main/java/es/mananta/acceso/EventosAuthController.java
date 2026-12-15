package es.mananta.acceso;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import io.swagger.v3.oas.annotations.Hidden;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import es.mananta.comun.seguridad.SinSesion;

/**
 * Receptor del webhook de eventos de usuario de auth-server (S09). Público (lo llama auth-server, no el
 * navegador) y sin CSRF: la autenticidad la da la firma HMAC del cuerpo ({@link FirmaEventosAuth}).
 * <ul>
 *   <li>firma ausente, inválida o fuera de la ventana, o sin secreto configurado → {@code 401};</li>
 *   <li>cuerpo que no se entiende → {@code 400} (auth-server lo descarta);</li>
 *   <li>evento aplicado, repetido, antiguo o sin efecto → {@code 204};</li>
 *   <li>auth-server no responde al consultar un dato → {@code 503} (auth-server lo reintenta).</li>
 * </ul>
 */
@RestController
@SinSesion(motivo = "Lo llama auth-server; lo protege la firma HMAC del cuerpo")
@Hidden
class EventosAuthController {

    static final String RUTA = "/api/integracion/auth/eventos";

    private static final int MAX_CUERPO = 16 * 1024;

    private static final Logger LOG = LoggerFactory.getLogger(EventosAuthController.class);

    private final PropiedadesAuth propiedades;
    private final EventosAuth eventos;
    private final JsonMapper json;

    EventosAuthController(PropiedadesAuth propiedades, EventosAuth eventos, JsonMapper json) {
        this.propiedades = propiedades;
        this.eventos = eventos;
        this.json = json;
    }

    @PostMapping(RUTA)
    ResponseEntity<Void> recibir(
            @RequestHeader(name = "X-Auth-Signature", required = false) String firma,
            @RequestHeader(name = "X-Auth-Event-Id", required = false) String idCabecera,
            @RequestBody(required = false) byte[] cuerpo) {
        String secreto = propiedades.webhook().secreto();
        if (secreto == null || secreto.isBlank()) {
            LOG.warn("Aviso de auth-server rechazado: falta el secreto del webhook (MANANTA_AUTH_WEBHOOK_SECRET)");
            throw new ExcepcionNegocio(CodigoError.NO_AUTENTICADO);
        }
        if (cuerpo == null || cuerpo.length > MAX_CUERPO
                || !FirmaEventosAuth.valida(firma, cuerpo, secreto, Instant.now().getEpochSecond())) {
            LOG.warn("Aviso de auth-server rechazado: firma ausente o no válida");
            throw new ExcepcionNegocio(CodigoError.NO_AUTENTICADO);
        }
        EventosAuth.Evento evento = interpretar(cuerpo, idCabecera);
        EventosAuth.Resultado resultado = eventos.procesar(evento);
        LOG.info("Aviso de auth-server {} (evento={}, tipo={})", resultado, evento.id(), evento.tipo());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private EventosAuth.Evento interpretar(byte[] cuerpo, String idCabecera) {
        JsonNode nodo;
        try {
            nodo = json.readTree(cuerpo);
        } catch (RuntimeException e) {
            throw invalido("cuerpo que no es JSON");
        }
        String id = texto(nodo, "id");
        String tipo = texto(nodo, "type");
        String app = texto(nodo, "app");
        if (id == null || id.length() > 100 || tipo == null || tipo.length() > 60) {
            throw invalido("falta id o type");
        }
        if (idCabecera != null && !idCabecera.equals(id)) {
            throw invalido("X-Auth-Event-Id distinto del id del cuerpo");
        }
        if (app != null && !PropiedadesAuth.APLICACION.equals(app)) {
            throw invalido("evento de otra aplicación");
        }
        long timeMs;
        if (nodo.hasNonNull("timeMs")) {
            timeMs = nodo.get("timeMs").asLong();
        } else if (nodo.hasNonNull("time")) {
            timeMs = nodo.get("time").asLong() * 1000;
        } else {
            throw invalido("sin instante");
        }
        String sub = texto(nodo, "sub");
        if (sub != null && sub.length() > 255) {
            throw invalido("sub demasiado largo");
        }
        return new EventosAuth.Evento(id, tipo, sub, timeMs, texto(nodo, "scope"));
    }

    private static String texto(JsonNode nodo, String campo) {
        JsonNode valor = nodo == null ? null : nodo.get(campo);
        return valor == null || !valor.isString() || valor.asString().isBlank() ? null : valor.asString();
    }

    private static ExcepcionNegocio invalido(String motivo) {
        LOG.warn("Aviso de auth-server con firma válida pero no interpretable: {}", motivo);
        return new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
    }
}

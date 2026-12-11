package es.mananta;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Function;

import com.jayway.jsonpath.JsonPath;

/** Acceso de las pruebas a la API de Mailpit: bandeja y rechazos SMTP provocados («chaos»). */
public final class Mailpit {

    private final HttpClient http = HttpClient.newHttpClient();
    private final Function<String, URI> url;

    public Mailpit(Function<String, URI> url) {
        this.url = url;
    }

    /** Identificadores de los mensajes recibidos para una dirección. */
    public List<String> mensajesPara(String direccion) {
        String consulta = URLEncoder.encode("to:\"" + direccion + "\"", StandardCharsets.UTF_8);
        return JsonPath.read(get("/api/v1/search?query=" + consulta), "$.messages[*].ID");
    }

    /** Mensaje completo en JSON (From, ReplyTo, Subject, HTML, Text, Attachments…). */
    public String mensaje(String id) {
        return get("/api/v1/message/" + id);
    }

    /** El servidor responderá {@code codigo} a cada destinatario (RCPT TO). */
    public void rechazarDestinatarios(int codigo) {
        caos(codigo, 100);
    }

    /** Vuelve a aceptar todo. */
    public void aceptarTodo() {
        caos(451, 0);
    }

    private void caos(int codigo, int probabilidad) {
        String cuerpo = """
                {"Sender":{"ErrorCode":451,"Probability":0},
                 "Recipient":{"ErrorCode":%d,"Probability":%d},
                 "Authentication":{"ErrorCode":535,"Probability":0}}
                """.formatted(codigo, probabilidad);
        enviar(HttpRequest.newBuilder(url.apply("/api/v1/chaos"))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(cuerpo))
                .build());
    }

    private String get(String ruta) {
        return enviar(HttpRequest.newBuilder(url.apply(ruta)).GET().build());
    }

    private String enviar(HttpRequest peticion) {
        try {
            HttpResponse<String> respuesta = http.send(peticion, HttpResponse.BodyHandlers.ofString());
            if (respuesta.statusCode() != 200) {
                throw new IllegalStateException("Mailpit respondió " + respuesta.statusCode() + ": " + respuesta.body());
            }
            return respuesta.body();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}

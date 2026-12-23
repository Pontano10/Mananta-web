package es.mananta;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** Servicio de VeriFactu simulado (S43): guarda los mensajes que recibe y contesta lo que diga cada prueba. */
public final class AeatSimulada {

    public static final String CLAVE = "clave-solo-de-prueba";
    private static final String NS = "https://www2.agenciatributaria.gob.es/static_files/common/internet/dep/aplicaciones/"
            + "es/aeat/tike/cont/ws/";
    private static final Pattern REGISTRO =
            Pattern.compile("<sf:(RegistroAlta|RegistroAnulacion) .*?</sf:\\1>", Pattern.DOTALL);
    private static Path certificado;

    private final HttpServer servidor;
    private final List<Mensaje> mensajes = new CopyOnWriteArrayList<>();
    private volatile Function<Mensaje, Respuesta> guion = AeatSimulada::todoCorrecto;

    /** Mensaje recibido. */
    public record Mensaje(String xml) {

        public List<String> registros() {
            return REGISTRO.matcher(xml).results().map(MatchResult::group).toList();
        }

        public String emisor() {
            return dato(xml, "NIF");
        }
    }

    /** Respuesta HTTP. */
    public record Respuesta(int estado, String cuerpo) {
    }

    AeatSimulada() {
        try {
            servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        servidor.createContext("/", this::atender);
        servidor.start();
    }

    public String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort() + "/VerifactuSOAP";
    }

    private void atender(HttpExchange intercambio) throws IOException {
        Mensaje mensaje = new Mensaje(new String(intercambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        mensajes.add(mensaje);
        Respuesta respuesta = guion.apply(mensaje);
        byte[] cuerpo = respuesta.cuerpo().getBytes(StandardCharsets.UTF_8);
        intercambio.getResponseHeaders().add("Content-Type", "text/xml; charset=utf-8");
        intercambio.sendResponseHeaders(respuesta.estado(), cuerpo.length == 0 ? -1 : cuerpo.length);
        intercambio.getResponseBody().write(cuerpo);
        intercambio.close();
    }

    /** Vuelve a contestar que todo es correcto y olvida lo recibido. */
    public void reiniciar() {
        guion = AeatSimulada::todoCorrecto;
        mensajes.clear();
    }

    public void responder(Function<Mensaje, Respuesta> nuevo) {
        guion = nuevo;
    }

    /** Mensajes recibidos de un emisor. */
    public List<Mensaje> de(String nif) {
        return mensajes.stream().filter(m -> nif.equals(m.emisor())).toList();
    }

    public static Respuesta todoCorrecto(Mensaje m) {
        return respuesta(m, "Correcto", "");
    }

    /** La misma respuesta para todos los registros; {@code extra} va tras el estado (código, descripción, duplicado). */
    public static Respuesta respuesta(Mensaje m, String estado, String extra) {
        StringBuilder lineas = new StringBuilder();
        for (String r : m.registros()) {
            boolean anulacion = r.startsWith("<sf:RegistroAnulacion");
            String sufijo = anulacion ? "Anulada" : "";
            lineas.append("<sfR:RespuestaLinea><sfR:IDFactura><sf:IDEmisorFactura>")
                    .append(dato(r, "IDEmisorFactura" + sufijo)).append("</sf:IDEmisorFactura><sf:NumSerieFactura>")
                    .append(dato(r, "NumSerieFactura" + sufijo))
                    .append("</sf:NumSerieFactura><sf:FechaExpedicionFactura>")
                    .append(dato(r, "FechaExpedicionFactura" + sufijo))
                    .append("</sf:FechaExpedicionFactura></sfR:IDFactura><sfR:Operacion><sf:TipoOperacion>")
                    .append(anulacion ? "Anulacion" : "Alta")
                    .append("</sf:TipoOperacion></sfR:Operacion><sfR:EstadoRegistro>").append(estado)
                    .append("</sfR:EstadoRegistro>").append(extra).append("</sfR:RespuestaLinea>");
        }
        boolean rechazado = "Incorrecto".equals(estado);
        return new Respuesta(200, """
                <?xml version="1.0" encoding="UTF-8"?><env:Envelope xmlns:env="http://schemas.xmlsoap.org/soap/envelope/">\
                <env:Body><sfR:RespuestaRegFactuSistemaFacturacion xmlns:sfR="%sRespuestaSuministro.xsd" \
                xmlns:sf="%sSuministroInformacion.xsd">%s<sfR:Cabecera><sf:ObligadoEmision><sf:NombreRazon>Entidad\
                </sf:NombreRazon><sf:NIF>%s</sf:NIF></sf:ObligadoEmision></sfR:Cabecera><sfR:TiempoEsperaEnvio>60\
                </sfR:TiempoEsperaEnvio><sfR:EstadoEnvio>%s</sfR:EstadoEnvio>%s\
                </sfR:RespuestaRegFactuSistemaFacturacion></env:Body></env:Envelope>"""
                .formatted(NS, NS, rechazado ? "" : "<sfR:CSV>A-PRUEBA123</sfR:CSV>", m.emisor(),
                        rechazado ? "Incorrecto" : "Correcto", lineas));
    }

    public static String dato(String xml, String nombre) {
        var m = Pattern.compile("<sf:" + nombre + ">([^<]*)<").matcher(xml);
        return m.find() ? m.group(1) : null;
    }

    /** Certificado autofirmado creado para esta ejecución. */
    public static synchronized Path certificado() {
        if (certificado == null) {
            try {
                Path carpeta = Files.createTempDirectory("mananta-aeat");
                Path fichero = carpeta.resolve("certificado.p12");
                Process proceso = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                        "-genkeypair", "-alias", "mananta", "-keyalg", "EC", "-groupname", "secp256r1", "-validity", "2",
                        "-dname", "CN=localhost", "-ext", "san=dns:localhost,ip:127.0.0.1", "-storetype", "PKCS12",
                        "-keystore", fichero.toString(), "-storepass", CLAVE)
                        .redirectErrorStream(true).redirectOutput(carpeta.resolve("keytool.log").toFile()).start();
                if (!proceso.waitFor(60, TimeUnit.SECONDS) || proceso.exitValue() != 0) {
                    throw new IllegalStateException("keytool no pudo crear el certificado de prueba");
                }
                fichero.toFile().deleteOnExit();
                certificado = fichero;
            } catch (IOException e) {
                throw new IllegalStateException(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        return certificado;
    }
}

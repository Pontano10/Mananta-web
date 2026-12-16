package es.mananta.secretaria;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import es.mananta.acceso.UsuarioService;
import es.mananta.acceso.api.ContactoUsuario;
import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.api.FichaContacto;
import es.mananta.comun.correo.CorreoNuevo;
import es.mananta.comun.correo.ServicioCorreo;

/**
 * Correos de una convocatoria (S24). La dirección de cada convocado se mira al enviar: la de su ficha activa
 * y, si no tiene, la de su acceso. Cada dirección recibe un solo correo de cada tipo de aviso: lo garantiza el
 * registro de envíos (huella de la dirección, nunca la dirección), con la convocatoria bloqueada mientras
 * tanto y una restricción única en la base de datos.
 */
@Component
class AvisoConvocatoria {

    static final String CONVOCATORIA = "CONVOCATORIA";
    static final String CANCELACION = "CANCELACION";
    private static final Locale ES = Locale.of("es", "ES");
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM 'de' yyyy", ES);
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm", ES);

    private final ContactosCensoService censo;
    private final UsuarioService usuarios;
    private final ServicioCorreo correo;
    private final EnvioConvocatoriaRepository envios;
    private final String urlPublica;

    AvisoConvocatoria(ContactosCensoService censo, UsuarioService usuarios, ServicioCorreo correo,
            EnvioConvocatoriaRepository envios, @Value("${mananta.url-publica:}") String urlPublica) {
        this.censo = censo;
        this.usuarios = usuarios;
        this.correo = correo;
        this.envios = envios;
        this.urlPublica = urlPublica == null ? "" : urlPublica.strip().replaceAll("/+$", "");
    }

    static String cambio(int numero) {
        return "CAMBIO_" + numero;
    }

    /** Dirección actual de cada convocado que tiene una válida (convocado → dirección). */
    Map<UUID, Direccion> direcciones(List<Convocado> convocados) {
        Set<UUID> conFicha = convocados.stream().map(Convocado::getHermanoId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, FichaContacto> fichas = censo.fichasActivas(conFicha).stream()
                .collect(Collectors.toMap(FichaContacto::id, Function.identity()));
        Map<UUID, Direccion> resultado = new LinkedHashMap<>();
        for (Convocado convocado : convocados) {
            FichaContacto ficha = convocado.getHermanoId() == null ? null : fichas.get(convocado.getHermanoId());
            Direccion direccion = ficha == null ? null : direccion(ficha.email(), ficha.nombre());
            if (direccion == null && convocado.getUsuarioId() != null) {
                direccion = usuarios.contacto(convocado.getUsuarioId())
                        .map((ContactoUsuario c) -> direccion(c.email(), c.nombre())).orElse(null);
            }
            if (direccion != null) {
                resultado.put(convocado.getId(), direccion);
            }
        }
        return resultado;
    }

    /** Huellas de las direcciones que ya recibieron este tipo de aviso, con la fecha del envío. */
    Map<String, java.time.Instant> enviados(UUID convocatoriaId, String tipo) {
        return envios.findByConvocatoriaIdAndTipo(convocatoriaId, tipo).stream()
                .collect(Collectors.toMap(EnvioConvocatoria::getEmailHuella, EnvioConvocatoria::getCreado, (a, b) -> a));
    }

    /**
     * Envía el aviso a las direcciones de los convocados que aún no lo han recibido y devuelve cuántos
     * correos se han puesto en cola. Quien llama tiene la convocatoria bloqueada.
     */
    int enviar(Convocatoria c, String tipoActo, List<String> puntos, List<Convocado> convocados, String tipo) {
        Set<String> yaEnviados = enviados(c.getId(), tipo).keySet();
        Map<String, Convocado> porHuella = new LinkedHashMap<>();
        Map<String, Direccion> datos = new HashMap<>();
        direcciones(convocados).forEach((convocadoId, direccion) -> {
            if (!yaEnviados.contains(direccion.huella()) && !porHuella.containsKey(direccion.huella())) {
                porHuella.put(direccion.huella(), convocados.stream().filter(v -> v.getId().equals(convocadoId))
                        .findFirst().orElseThrow());
                datos.put(direccion.huella(), direccion);
            }
        });
        if (porHuella.isEmpty()) {
            return 0;
        }
        String clave = tipo.equals(CONVOCATORIA) ? "convocatoria" : tipo.equals(CANCELACION) ? "convocatoria.cancelada"
                : "convocatoria.cambio";
        String asunto = correo.texto(clave + ".asunto", c.getTitulo());
        Map<String, Object> comunes = variables(c, tipoActo, puntos, correo.texto(clave + ".intro"),
                tipo.equals(CANCELACION));
        porHuella.forEach((huella, convocado) -> {
            Direccion direccion = datos.get(huella);
            Map<String, Object> variables = new HashMap<>(comunes);
            variables.put("nombrePersona", direccion.nombre() == null ? "" : direccion.nombre());
            UUID correoId = correo.encolar(new CorreoNuevo(direccion.email(), asunto, "convocatoria", variables));
            envios.saveAndFlush(new EnvioConvocatoria(c.getId(), convocado.getId(), huella, tipo, correoId));
        });
        return porHuella.size();
    }

    private Map<String, Object> variables(Convocatoria c, String tipoActo, List<String> puntos, String intro,
            boolean cancelada) {
        ZonedDateTime primera = c.getPrimera().atZone(ConvocatoriasService.MADRID);
        Map<String, Object> variables = new HashMap<>();
        variables.put("intro", intro);
        variables.put("titulo", c.getTitulo());
        variables.put("tipoActo", tipoActo);
        variables.put("fecha", FECHA.format(primera));
        variables.put("horaPrimera", HORA.format(primera));
        variables.put("horaSegunda", c.getSegunda() == null ? ""
                : HORA.format(c.getSegunda().atZone(ConvocatoriasService.MADRID)));
        variables.put("lugar", c.getLugar() == null ? "" : c.getLugar());
        variables.put("observaciones", c.getObservaciones() == null ? "" : c.getObservaciones());
        variables.put("puntos", List.copyOf(puntos));
        variables.put("cancelada", cancelada);
        variables.put("enlace", urlPublica.isEmpty() ? "" : urlPublica + "/portal/convocatorias/" + c.getId());
        return variables;
    }

    private static Direccion direccion(String email, String nombre) {
        if (email == null) {
            return null;
        }
        String limpio = email.strip().toLowerCase(Locale.ROOT);
        return ServicioCorreo.direccionValida(limpio) ? new Direccion(limpio, huella(limpio), nombre) : null;
    }

    static String huella(String email) {
        try {
            byte[] resumen = MessageDigest.getInstance("SHA-256").digest(email.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(resumen);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }

    /** Dirección normalizada, su huella y el nombre para el saludo. */
    record Direccion(String email, String huella, String nombre) {
    }
}

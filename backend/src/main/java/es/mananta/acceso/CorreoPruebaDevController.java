package es.mananta.acceso;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.correo.CorreoNuevo;
import es.mananta.comun.correo.ServicioCorreo;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.EntidadResumen;
import es.mananta.comun.seguridad.SoloSesion;

/**
 * Solo en el perfil {@code dev}: envía a la persona que ha entrado un correo de prueba con la marca de
 * su entidad activa, para comprobar en Mailpit la cola, las plantillas y el remitente. Solo puede
 * escribirse a sí misma; en producción el endpoint no existe.
 */
@RestController
@SoloSesion(motivo = "Solo en dev; la persona solo se escribe a sí misma")
@Profile("dev")
class CorreoPruebaDevController {

    private final UsuarioService usuarios;
    private final EntidadService entidades;
    private final ServicioCorreo correo;

    CorreoPruebaDevController(UsuarioService usuarios, EntidadService entidades, ServicioCorreo correo) {
        this.usuarios = usuarios;
        this.entidades = entidades;
        this.correo = correo;
    }

    @PostMapping("/api/dev/correo-prueba")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Map<String, UUID> enviarPrueba() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Usuario usuario = ContextoEntidad.usuario()
                .flatMap(usuarios::buscar)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
        String nombreEntidad = entidades.buscar(entidad).map(EntidadResumen::nombre)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.SIN_ENTIDAD_ACTIVA));
        UUID id = correo.encolar(new CorreoNuevo(
                usuario.getEmail(),
                correo.texto("prueba.asunto", nombreEntidad),
                "prueba",
                Map.of("nombrePersona", Objects.requireNonNullElse(usuario.getNombre(), usuario.getEmail()))));
        return Map.of("id", id);
    }
}

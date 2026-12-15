package es.mananta.entidad;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import es.mananta.comun.ficheros.DescargaFichero;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.comun.seguridad.SoloSesion;
import es.mananta.entidad.api.Logotipo;
import es.mananta.entidad.api.ModuloOpcional;
import es.mananta.entidad.api.ReglaAntiguedad;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * Configuración de la entidad activa (S10): datos, imagen y módulos opcionales. Solo quien tiene
 * Configuración (hoy, el Administrador). El tipo, el nombre y el CIF solo los cambia el SuperAdmin.
 */
@RestController
@Tag(name = "Entidad: configuración", description = "Datos, imagen y módulos de la entidad activa")
class ConfiguracionController {

    private static final String RUTA = "/api/entidad/configuracion";

    private final ConfiguracionEntidades configuracion;

    ConfiguracionController(ConfiguracionEntidades configuracion) {
        this.configuracion = configuracion;
    }

    @GetMapping(RUTA)
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver la configuración", description = "El IBAN solo muestra sus 4 últimos caracteres.")
    public ConfiguracionEntidad ver() {
        return configuracion.ver();
    }

    @PutMapping(RUTA)
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Modificar la configuración",
            description = "IBAN vacío lo deja como está; quitarIban lo borra. Tipo, nombre y CIF se ignoran.")
    public ConfiguracionEntidad modificar(@Valid @RequestBody FormularioConfiguracion formulario) {
        return configuracion.configurar(formulario);
    }

    @PutMapping(path = RUTA + "/logotipo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Subir el logotipo", description = "PNG, JPEG o WebP de 1 MB como mucho.")
    public ConfiguracionEntidad subirLogotipo(@RequestPart("fichero") MultipartFile fichero) {
        return configuracion.subirLogotipo(fichero);
    }

    @DeleteMapping(RUTA + "/logotipo")
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Quitar el logotipo")
    public ConfiguracionEntidad quitarLogotipo() {
        return configuracion.quitarLogotipo();
    }

    @PutMapping(RUTA + "/modulos/{modulo}")
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Activar o desactivar un módulo opcional")
    public ConfiguracionEntidad cambiarModulo(@PathVariable ModuloOpcional modulo,
            @Valid @RequestBody CambioModulo cambio) {
        return configuracion.cambiarModulo(modulo, cambio.activo());
    }

    @PutMapping(RUTA + "/antiguedad")
    @RequierePermiso(modulo = Modulo.CONFIGURACION, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar la regla de antigüedad",
            description = "Cómo cuenta la antigüedad de quien vuelve tras una baja. Recalcula la de todo el censo.")
    public ConfiguracionEntidad cambiarReglaAntiguedad(@Valid @RequestBody CambioRegla cambio) {
        return configuracion.cambiarReglaAntiguedad(cambio.regla());
    }

    /** Logotipo de la entidad activa, para cualquier persona de la entidad (cabecera de la aplicación). */
    @GetMapping(Logotipo.RUTA)
    @SoloSesion(motivo = "Cualquier persona de la entidad ve su logotipo; exige entidad activa")
    @Operation(summary = "Ver el logotipo de la entidad activa")
    public ResponseEntity<InputStreamResource> logotipo() {
        ContextoEntidad.entidadActivaObligatoria();
        return DescargaFichero.comoAdjunto(configuracion.logotipo());
    }

    record CambioModulo(@NotNull Boolean activo) {
    }

    record CambioRegla(@NotNull ReglaAntiguedad regla) {
    }
}

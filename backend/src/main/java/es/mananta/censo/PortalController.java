package es.mananta.censo;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.censo.api.DatosSolicitudCambio;
import es.mananta.censo.api.DependienteVista;
import es.mananta.censo.api.InicioPortal;
import es.mananta.censo.api.MisDatos;
import es.mananta.censo.api.SolicitudPortal;
import es.mananta.comun.seguridad.SoloSesion;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Portal del hermano (S20). No depende de la matriz de permisos: el portal es de cada hermano. La ficha sale
 * de su membresía en la entidad activa, nunca de un id del navegador; de otros, solo sus dependientes.
 */
@RestController
@RequestMapping("/api/portal")
@SoloSesion(motivo = "Portal: solo datos propios, comprobados por la membresía de la sesión en la entidad activa")
@Tag(name = "Portal del hermano", description = "Inicio, mis datos, mi familia y solicitudes de cambio")
class PortalController {

    private final PortalHermanoService portal;
    private final SolicitudCambioService solicitudes;
    private final ProteccionDatosService proteccion;

    PortalController(PortalHermanoService portal, SolicitudCambioService solicitudes,
            ProteccionDatosService proteccion) {
        this.portal = portal;
        this.solicitudes = solicitudes;
        this.proteccion = proteccion;
    }

    @GetMapping("/mis-datos/exportacion")
    @Operation(summary = "Descargar mis datos",
            description = "Todos mis datos en la entidad, en JSON (RGPD arts. 15 y 20). 404 sin_ficha; 10 por hora. "
                    + "Queda auditado.")
    public ResponseEntity<byte[]> exportarMisDatos() {
        return ProteccionDatosController.descarga(proteccion.exportarPropios());
    }

    @GetMapping("/inicio")
    @Operation(summary = "Inicio del portal",
            description = "Quién soy, mi pagador, mis dependientes y mi última solicitud. Sin ficha vinculada, ficha null.")
    public InicioPortal inicio() {
        return portal.inicio();
    }

    @GetMapping("/mis-datos")
    @Operation(summary = "Mis datos", description = "Mi ficha con DNI e IBAN enmascarados. 404 sin_ficha.")
    public MisDatos misDatos() {
        return portal.misDatos();
    }

    @GetMapping("/familia")
    @Operation(summary = "Mi familia", description = "Hermanos activos de los que soy pagador, con datos reducidos.")
    public List<DependienteVista> familia() {
        return portal.familia();
    }

    @GetMapping("/familia/{id}")
    @Operation(summary = "Uno de mis dependientes", description = "404 si no es un hermano activo del que soy pagador.")
    public DependienteVista dependiente(@PathVariable UUID id) {
        return portal.dependiente(id);
    }

    @GetMapping("/solicitud")
    @Operation(summary = "Mi última solicitud de cambio", description = "204 si no he enviado ninguna.")
    public ResponseEntity<SolicitudPortal> solicitud() {
        SolicitudPortal mia = solicitudes.mia();
        return mia == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(mia);
    }

    @PostMapping("/solicitud")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Pedir un cambio de mis datos",
            description = "Campo ausente: sin cambio; vacío: quitar el dato. 409 solicitud_pendiente; 422 sin cambios.")
    public SolicitudPortal pedir(@Valid @RequestBody DatosSolicitudCambio datos) {
        return solicitudes.crear(datos);
    }

    @DeleteMapping("/solicitud/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Anular mi solicitud pendiente", description = "404 si no es mía; 409 solicitud_resuelta.")
    public void anular(@PathVariable UUID id) {
        solicitudes.anular(id);
    }
}

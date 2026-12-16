package es.mananta.secretaria;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.acceso.PerfilService;
import es.mananta.acceso.api.PerfilResumen;
import es.mananta.calendario.EventosService;
import es.mananta.calendario.api.TipoActoResumen;
import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.api.HermanoReferencia;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.secretaria.api.AlcanceConvocatoria;
import es.mananta.secretaria.api.ConvocadoVista;
import es.mananta.secretaria.api.ConvocatoriaDetalle;
import es.mananta.secretaria.api.DatosAsistencia;
import es.mananta.secretaria.api.DatosCancelacion;
import es.mananta.secretaria.api.DatosConvocados;
import es.mananta.secretaria.api.DatosConvocatoria;
import es.mananta.secretaria.api.DatosQuorum;
import es.mananta.secretaria.api.EstadoConvocatoria;
import es.mananta.secretaria.api.PaginaConvocatorias;
import es.mananta.secretaria.api.ResultadoEnvio;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

/** Convocatorias de Secretaría (S24). Leer exige {@code SECRETARIA:VER}; todo lo demás, {@code EDITAR}. */
@RestController
@RequestMapping("/api/secretaria")
@Tag(name = "Secretaría", description = "Convocatorias: redactar, convocar por correo, reenviar, asistencia y quórum")
class ConvocatoriasController {

    private final ConvocatoriasService convocatorias;
    private final AsistenciaService asistencia;
    private final EventosService eventos;
    private final PerfilService perfiles;
    private final ContactosCensoService censo;

    ConvocatoriasController(ConvocatoriasService convocatorias, AsistenciaService asistencia, EventosService eventos,
            PerfilService perfiles, ContactosCensoService censo) {
        this.convocatorias = convocatorias;
        this.asistencia = asistencia;
        this.eventos = eventos;
        this.perfiles = perfiles;
        this.censo = censo;
    }

    @GetMapping("/convocatorias")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver las convocatorias", description = "De 50 en 50, de la más reciente a la más antigua; "
            + "por estado y año (opcionales).")
    public PaginaConvocatorias listar(@RequestParam(required = false) EstadoConvocatoria estado,
            @RequestParam(required = false) Integer anio, @RequestParam(defaultValue = "0") int pagina) {
        return convocatorias.listar(estado, anio, pagina);
    }

    @GetMapping("/convocatorias/{id}")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver una convocatoria", description = "Con orden del día, destinatarios y quórum. 404 si no es de la entidad.")
    public ConvocatoriaDetalle ver(@PathVariable UUID id) {
        return convocatorias.detalle(id);
    }

    @GetMapping("/convocatorias/{id}/convocados")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Convocados", description = "Con su confirmación, su asistencia y si ya recibieron el correo.")
    public List<ConvocadoVista> convocados(@PathVariable UUID id) {
        return convocatorias.convocados(id);
    }

    @GetMapping("/convocatorias/{id}/alcance")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.VER)
    @Operation(summary = "A cuántos llega", description = "Convocados, correos distintos, sin correo y pendientes de recibirla.")
    public AlcanceConvocatoria alcance(@PathVariable UUID id) {
        return convocatorias.alcance(id);
    }

    @PostMapping("/convocatorias")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Preparar una convocatoria", description = "Queda como borrador. 422 si algo no es válido.")
    public ConvocatoriaDetalle crear(@Valid @RequestBody DatosConvocatoria datos) {
        return convocatorias.crear(datos);
    }

    @PutMapping("/convocatorias/{id}")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar una convocatoria", description = "En borrador, todo; convocada, solo fecha, horas, "
            + "lugar y observaciones (409 estado_no_valido si cambia lo demás).")
    public ConvocatoriaDetalle cambiar(@PathVariable UUID id, @Valid @RequestBody DatosConvocatoria datos) {
        return convocatorias.actualizar(id, datos);
    }

    @DeleteMapping("/convocatorias/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar un borrador", description = "409 estado_no_valido si ya se convocó (hay que cancelarla).")
    public void borrar(@PathVariable UUID id) {
        convocatorias.borrar(id);
    }

    @PostMapping("/convocatorias/{id}/convocar")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Convocar", description = "Fija los convocados, crea el evento del calendario y envía el correo. "
            + "422 si no hay nadie a quien convocar o la fecha ha pasado; 429 si se envía demasiado.")
    public ResultadoEnvio convocar(@PathVariable UUID id) {
        return convocatorias.convocar(id);
    }

    @PostMapping("/convocatorias/{id}/reenviar")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Reenviar", description = "Solo a las direcciones que aún no la han recibido; nunca duplica.")
    public ResultadoEnvio reenviar(@PathVariable UUID id) {
        return convocatorias.reenviar(id);
    }

    @PostMapping("/convocatorias/{id}/avisar-cambio")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Avisar de un cambio", description = "Un correo a cada convocado con los datos actuales.")
    public ResultadoEnvio avisarCambio(@PathVariable UUID id) {
        return convocatorias.avisarCambio(id);
    }

    @PostMapping("/convocatorias/{id}/convocados")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Añadir convocados", description = "Hermanos activos; reciben el correo con «Reenviar».")
    public ConvocatoriaDetalle anadirConvocados(@PathVariable UUID id, @Valid @RequestBody DatosConvocados datos) {
        return convocatorias.anadirConvocados(id, datos.hermanos());
    }

    @PostMapping("/convocatorias/{id}/cancelar")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cancelar", description = "Cancela también su evento. Con avisar, un correo a cada convocado.")
    public ResultadoEnvio cancelar(@PathVariable UUID id, @RequestBody(required = false) DatosCancelacion datos) {
        return convocatorias.cancelar(id, datos != null && datos.conAviso());
    }

    @PutMapping("/convocatorias/{id}/asistencia")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Marcar asistencia", description = "Desde el día de la reunión hasta cerrarla (409 si no).")
    public ConvocatoriaDetalle marcarAsistencia(@PathVariable UUID id, @Valid @RequestBody DatosAsistencia datos) {
        return asistencia.marcar(id, datos.cambios());
    }

    @PutMapping("/convocatorias/{id}/quorum")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar el quórum", description = "Porcentaje de convocados; en primera, vacío = mitad más uno.")
    public ConvocatoriaDetalle cambiarQuorum(@PathVariable UUID id, @Valid @RequestBody DatosQuorum datos) {
        return asistencia.cambiarQuorum(id, datos.quorumPrimera(), datos.segundaONada());
    }

    @PostMapping("/convocatorias/{id}/cerrar-asistencia")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cerrar la asistencia", description = "La convocatoria pasa a celebrada.")
    public ConvocatoriaDetalle cerrar(@PathVariable UUID id) {
        return asistencia.cerrar(id);
    }

    @PostMapping("/convocatorias/{id}/reabrir-asistencia")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Reabrir la asistencia", description = "Vuelve a convocada para corregir la lista.")
    public ConvocatoriaDetalle reabrir(@PathVariable UUID id) {
        return asistencia.reabrir(id);
    }

    @GetMapping("/tipos-acto")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Actos propios para elegir el tipo de convocatoria")
    public List<TipoActoResumen> tiposActo() {
        return eventos.tiposActo();
    }

    @GetMapping("/destinatarios/perfiles")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Perfiles y cargos que se pueden convocar")
    public List<PerfilResumen> perfiles() {
        return perfiles.perfiles();
    }

    @GetMapping("/destinatarios/hermanos")
    @RequierePermiso(modulo = Modulo.SECRETARIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Buscar hermanos activos para convocar", description = "Por número o nombre; como mucho 20.")
    public List<HermanoReferencia> buscarHermanos(@RequestParam(defaultValue = "") @Size(max = 100) String buscar) {
        return censo.buscarActivos(buscar);
    }
}

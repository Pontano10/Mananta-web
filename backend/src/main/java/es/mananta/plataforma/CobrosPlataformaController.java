package es.mananta.plataforma;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.seguridad.SoloSuperAdmin;
import es.mananta.suscripcion.CobroEntidadesService;
import es.mananta.suscripcion.CuotasService;
import es.mananta.suscripcion.ImpagosService;
import es.mananta.suscripcion.MandatosEntidadService;
import es.mananta.suscripcion.api.AcreedorMananta;
import es.mananta.suscripcion.api.ConfiguracionCobros;
import es.mananta.suscripcion.api.DatosAcreedor;
import es.mananta.suscripcion.api.CuotaEntidad;
import es.mananta.suscripcion.api.DatosAnulacionCobro;
import es.mananta.suscripcion.api.DatosCobroCuota;
import es.mananta.suscripcion.api.DatosDevolucionCobro;
import es.mananta.suscripcion.api.DatosMandatoEntidad;
import es.mananta.suscripcion.api.DatosMotivo;
import es.mananta.suscripcion.api.DatosRemesaCobro;
import es.mananta.suscripcion.api.DatosVistaPreviaCobro;
import es.mananta.suscripcion.api.DetalleRemesaCobro;
import es.mananta.suscripcion.api.EstadoCuotaMensual;
import es.mananta.suscripcion.api.FicheroRemesaCobro;
import es.mananta.suscripcion.api.MandatoEntidad;
import es.mananta.suscripcion.api.MandatosEntidad;
import es.mananta.suscripcion.api.PaginaCuotas;
import es.mananta.suscripcion.api.PaginaRemesasCobro;
import es.mananta.suscripcion.api.VistaPreviaCobro;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Cobro mensual de Mananta a las entidades por remesa SEPA, para el SuperAdmin (S39). */
@RestController
@SoloSuperAdmin
@Tag(name = "Plataforma: cobro a las entidades", description = "Solo SuperAdmin")
class CobrosPlataformaController {

    private static final String COBROS = "/api/plataforma/cobros";
    private static final String REMESAS = COBROS + "/remesas";
    private static final String CUOTAS = COBROS + "/cuotas";
    private static final String MANDATOS = "/api/plataforma/entidades/{id}/mandatos";

    private final CobroEntidadesService cobros;
    private final CuotasService cuotas;
    private final MandatosEntidadService mandatos;
    private final ImpagosService impagos;

    CobrosPlataformaController(CobroEntidadesService cobros, CuotasService cuotas, MandatosEntidadService mandatos,
            ImpagosService impagos) {
        this.impagos = impagos;
        this.cobros = cobros;
        this.cuotas = cuotas;
        this.mandatos = mandatos;
    }

    @GetMapping(COBROS + "/acreedor")
    @Operation(summary = "Ver los datos de Mananta como acreedor", description = "El IBAN, enmascarado.")
    public AcreedorMananta acreedor() {
        return mandatos.acreedor();
    }

    @PutMapping(COBROS + "/acreedor")
    @Operation(summary = "Guardar los datos de Mananta como acreedor", description = "Sin IBAN se mantiene el guardado.")
    public AcreedorMananta guardarAcreedor(@Valid @RequestBody DatosAcreedor datos) {
        return mandatos.guardarAcreedor(datos);
    }

    @GetMapping(COBROS + "/configuracion")
    @Operation(summary = "Valores propuestos para una remesa nueva")
    public ConfiguracionCobros configuracion() {
        return cobros.configuracion();
    }

    @GetMapping(MANDATOS)
    @Operation(summary = "Mandatos de una entidad", description = "El vigente, el historial y la referencia propuesta.")
    public MandatosEntidad mandatos(@PathVariable UUID id) {
        return mandatos.listar(id);
    }

    @PostMapping(MANDATOS)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Registrar el mandato de una entidad")
    public MandatoEntidad crearMandato(@PathVariable UUID id, @Valid @RequestBody DatosMandatoEntidad datos) {
        return mandatos.crear(id, datos);
    }

    @PostMapping(MANDATOS + "/{mandato}/cancelacion")
    @Operation(summary = "Cancelar el mandato de una entidad")
    public MandatoEntidad cancelarMandato(@PathVariable UUID id, @PathVariable UUID mandato,
            @Valid @RequestBody DatosMotivo datos) {
        return mandatos.cancelar(id, mandato, datos.motivo());
    }

    @PostMapping(REMESAS + "/vista-previa")
    @Operation(summary = "Vista previa de la remesa de un mes", description = "Cargos por entidad y entidades que no entran.")
    public VistaPreviaCobro vistaPrevia(@Valid @RequestBody DatosVistaPreviaCobro datos) {
        return cobros.vistaPrevia(datos);
    }

    @PostMapping(REMESAS)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Generar la remesa de un mes", description = "Crea las cuotas del mes y el fichero pain.008.")
    public DetalleRemesaCobro generar(@Valid @RequestBody DatosRemesaCobro datos) {
        return cobros.generar(datos);
    }

    @GetMapping(REMESAS)
    @Operation(summary = "Listar las remesas de Mananta")
    public PaginaRemesasCobro listar(@RequestParam(defaultValue = "0") int pagina) {
        return cobros.listar(pagina);
    }

    @GetMapping(REMESAS + "/{id}")
    @Operation(summary = "Ver una remesa de Mananta")
    public DetalleRemesaCobro detalle(@PathVariable UUID id) {
        return cobros.detalle(id);
    }

    @GetMapping(REMESAS + "/{id}/xml")
    @Operation(summary = "Descargar el fichero SEPA", description = "El mismo fichero que se generó; auditado.")
    public ResponseEntity<byte[]> xml(@PathVariable UUID id) {
        FicheroRemesaCobro d = cobros.descargar(id);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML).contentLength(d.contenido().length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(d.nombre(), StandardCharsets.UTF_8).build().toString())
                .body(d.contenido());
    }

    @PostMapping(REMESAS + "/{id}/carga")
    @Operation(summary = "Marcar la remesa como cargada")
    public DetalleRemesaCobro cargar(@PathVariable UUID id) {
        DetalleRemesaCobro detalle = cobros.cargar(id);
        // Las cuotas devueltas que se vuelven a cobrar quedan cobradas: puede resolver impagos (S40).
        impagos.revisarTodas();
        return detalle;
    }

    @PostMapping(REMESAS + "/{id}/anulacion")
    @Operation(summary = "Anular la remesa", description = "Sus cuotas vuelven a pendientes.")
    public DetalleRemesaCobro anular(@PathVariable UUID id, @Valid @RequestBody DatosAnulacionCobro datos) {
        return cobros.anular(id, datos.motivo(), Boolean.TRUE.equals(datos.confirmado()));
    }

    @PostMapping(REMESAS + "/{id}/adeudos/{adeudo}/devolucion")
    @Operation(summary = "Marcar un cargo como devuelto")
    public DetalleRemesaCobro devolver(@PathVariable UUID id, @PathVariable UUID adeudo,
            @Valid @RequestBody DatosDevolucionCobro datos) {
        DetalleRemesaCobro detalle = cobros.devolver(id, adeudo, datos.motivo(), datos.fecha());
        detalle.adeudos().stream().filter(a -> a.id().equals(adeudo)).findFirst()
                .ifPresent(a -> impagos.revisar(a.entidadId()));
        return detalle;
    }

    @GetMapping(CUOTAS)
    @Operation(summary = "Listar cuotas mensuales", description = "Sin filtros, las pendientes y las devueltas.")
    public PaginaCuotas cuotas(@RequestParam(required = false) UUID entidad,
            @RequestParam(required = false) EstadoCuotaMensual estado, @RequestParam(defaultValue = "0") int pagina) {
        return cuotas.listar(entidad, estado, pagina);
    }

    @PostMapping(CUOTAS + "/{id}/reintento")
    @Operation(summary = "Volver a cobrar una cuota devuelta", description = "Entra en la remesa siguiente.")
    public CuotaEntidad reintentar(@PathVariable UUID id) {
        return revisado(cuotas.reintentar(id));
    }

    @PostMapping(CUOTAS + "/{id}/cobro")
    @Operation(summary = "Marcar una cuota como cobrada por transferencia")
    public CuotaEntidad cobrar(@PathVariable UUID id, @Valid @RequestBody DatosCobroCuota datos) {
        return revisado(cuotas.cobrar(id, datos.fecha()));
    }

    @PostMapping(CUOTAS + "/{id}/anulacion")
    @Operation(summary = "Anular una cuota", description = "Ese mes no se cobra.")
    public CuotaEntidad anularCuota(@PathVariable UUID id, @Valid @RequestBody DatosMotivo datos) {
        return revisado(cuotas.anular(id, datos.motivo()));
    }

    /** Tras cambiar una cuota, revisa al momento el impago de su entidad (S40). */
    private CuotaEntidad revisado(CuotaEntidad cuota) {
        impagos.revisar(cuota.entidadId());
        return cuota;
    }
}

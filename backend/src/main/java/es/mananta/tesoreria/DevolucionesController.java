package es.mananta.tesoreria;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.tesoreria.api.AnalisisDevoluciones;
import es.mananta.tesoreria.api.DatosDevolucionManual;
import es.mananta.tesoreria.api.DatosVolverARemesar;
import es.mananta.tesoreria.api.DetalleRemesa;
import es.mananta.tesoreria.api.PaginaImportacionesDevolucion;
import es.mananta.tesoreria.api.ResultadoCobro;
import es.mananta.tesoreria.api.ResultadoDevoluciones;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;

/** Devoluciones de adeudos SEPA (S31): fichero pain.002 del banco, marcado a mano y nuevo intento de cobro. */
@RestController
@Validated
@Tag(name = "Tesorería: devoluciones", description = "Rechazos y devoluciones de los cargos de una remesa")
class DevolucionesController {

    private final DevolucionesService devoluciones;

    DevolucionesController(DevolucionesService devoluciones) {
        this.devoluciones = devoluciones;
    }

    @PostMapping(path = "/api/tesoreria/devoluciones/analisis", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Revisar un fichero de devoluciones sin aplicarlo",
            description = "pain.002.001.03 o .001.10 de hasta 5 MB. Devuelve qué cargos se marcarían como devueltos y "
                    + "qué operaciones no se aplicarán y por qué. 422 formato_no_admitido; 400 fichero_no_valido; 429.")
    public AnalisisDevoluciones analizar(@RequestPart("fichero") MultipartFile fichero) {
        return devoluciones.analizar(bytes(fichero));
    }

    @PostMapping(path = "/api/tesoreria/devoluciones", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Aplicar un fichero de devoluciones revisado",
            description = "Hay que enviar el mismo fichero, la huella y el total de la vista previa. 409 "
                    + "fichero_ya_importado (el mismo fichero no se aplica dos veces), devoluciones_cambiadas o "
                    + "fichero_distinto.")
    public ResultadoDevoluciones aplicar(@RequestPart("fichero") MultipartFile fichero,
            @RequestParam("huella") @Pattern(regexp = "^[0-9a-fA-F]{64}$") String huella,
            @RequestParam("totalEsperado") BigDecimal totalEsperado,
            @RequestParam(name = "gastos", required = false) BigDecimal gastos) {
        return devoluciones.aplicar(bytes(fichero), fichero.getOriginalFilename(), huella, totalEsperado, gastos);
    }

    @GetMapping("/api/tesoreria/devoluciones")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Ficheros de devoluciones importados, más recientes primero")
    public PaginaImportacionesDevolucion historial(@RequestParam(defaultValue = "0") int pagina) {
        return devoluciones.historial(pagina);
    }

    @PostMapping("/api/tesoreria/remesas/{id}/adeudos/{adeudoId}/devolucion")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Marcar a mano un cargo como devuelto",
            description = "Con el motivo del banco, la fecha y gastos opcionales. 404; 409 remesa_no_cargada o "
                    + "adeudo_ya_devuelto; 422.")
    public DetalleRemesa marcar(@PathVariable UUID id, @PathVariable UUID adeudoId,
            @Valid @RequestBody DatosDevolucionManual datos) {
        return devoluciones.marcar(id, adeudoId, datos);
    }

    @PostMapping("/api/tesoreria/remesas/{id}/rechazo")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "El banco rechazó la remesa entera: todos sus cargos quedan devueltos",
            description = "Para una remesa cargada. 404; 409 remesa_no_cargada o remesa_con_devoluciones; 422.")
    public DetalleRemesa rechazar(@PathVariable UUID id, @Valid @RequestBody DatosDevolucionManual datos) {
        return devoluciones.rechazar(id, datos);
    }

    @PostMapping("/api/tesoreria/recibos/volver-a-remesar")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Volver a remesar recibos devueltos",
            description = "Pasan a pendientes y la próxima remesa los propone. 409 recibo_no_devuelto; 422 "
                    + "recibo_no_encontrado o confirmacion_requerida (cuenta o mandato inválidos según el banco).")
    public ResultadoCobro volverARemesar(@Valid @RequestBody DatosVolverARemesar datos) {
        return devoluciones.volverARemesar(datos.recibos(), Boolean.TRUE.equals(datos.confirmado()));
    }

    private static byte[] bytes(MultipartFile fichero) {
        if (fichero.getSize() > LectorPain002.TAMANO_MAXIMO) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_DEMASIADO_GRANDE, "El fichero no puede pasar de 5 MB.");
        }
        try {
            return fichero.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

package es.mananta.tesoreria;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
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

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.tesoreria.api.CategoriaMovimientoVista;
import es.mananta.tesoreria.api.CuentaTesoreriaVista;
import es.mananta.tesoreria.api.DatosArchivo;
import es.mananta.tesoreria.api.DatosCategoriaMovimiento;
import es.mananta.tesoreria.api.DatosCierre;
import es.mananta.tesoreria.api.DatosCuentaTesoreria;
import es.mananta.tesoreria.api.DatosMovimiento;
import es.mananta.tesoreria.api.EjercicioVista;
import es.mananta.tesoreria.api.MovimientoVista;
import es.mananta.tesoreria.api.PaginaMovimientos;
import es.mananta.tesoreria.api.TipoMovimiento;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Libro de ingresos y gastos de la entidad activa (S33): cuentas, categorías, movimientos y ejercicios. */
@RestController
@RequestMapping("/api/tesoreria")
@Tag(name = "Tesorería: ingresos y gastos", description = "Libro, cuentas de caja y bancos, categorías y cierre de ejercicio")
class LibroController {

    private final LibroService libro;
    private final CuentasTesoreriaService cuentas;
    private final CategoriasMovimientoService categorias;
    private final EjerciciosContablesService ejercicios;

    LibroController(LibroService libro, CuentasTesoreriaService cuentas, CategoriasMovimientoService categorias,
            EjerciciosContablesService ejercicios) {
        this.libro = libro;
        this.cuentas = cuentas;
        this.categorias = categorias;
        this.ejercicios = ejercicios;
    }

    // --- Cuentas ----------------------------------------------------------------------------------

    @GetMapping("/cuentas")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Cuentas de caja y bancos con su saldo", description = "La primera vez crea «Caja» y «Banco». IBAN enmascarado.")
    public List<CuentaTesoreriaVista> cuentas() {
        return cuentas.listar();
    }

    @PostMapping("/cuentas")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Nueva cuenta", description = "409 nombre_repetido o ejercicio_cerrado; 422 validacion.")
    public CuentaTesoreriaVista crearCuenta(@Valid @RequestBody DatosCuentaTesoreria datos) {
        return cuentas.crear(datos);
    }

    @PutMapping("/cuentas/{id}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar una cuenta", description = "404; 409 nombre_repetido, cuenta_en_uso, ejercicio_cerrado o conflicto.")
    public CuentaTesoreriaVista modificarCuenta(@PathVariable UUID id, @Valid @RequestBody DatosCuentaTesoreria datos) {
        return cuentas.modificar(id, datos);
    }

    @PostMapping("/cuentas/{id}/archivo")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Archivar o recuperar una cuenta", description = "404; 409 cuenta_en_uso.")
    public CuentaTesoreriaVista archivarCuenta(@PathVariable UUID id, @Valid @RequestBody DatosArchivo datos) {
        return cuentas.archivar(id, datos.archivada());
    }

    // --- Categorías -------------------------------------------------------------------------------

    @GetMapping("/categorias-movimiento")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Categorías de ingreso y de gasto", description = "La primera vez crea las iniciales.")
    public List<CategoriaMovimientoVista> categorias() {
        return categorias.listar();
    }

    @PostMapping("/categorias-movimiento")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Nueva categoría", description = "409 nombre_repetido; 422 validacion.")
    public CategoriaMovimientoVista crearCategoria(@Valid @RequestBody DatosCategoriaMovimiento datos) {
        return categorias.crear(datos);
    }

    @PutMapping("/categorias-movimiento/{id}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Renombrar una categoría", description = "404; 409 nombre_repetido o conflicto.")
    public CategoriaMovimientoVista modificarCategoria(@PathVariable UUID id,
            @Valid @RequestBody DatosCategoriaMovimiento datos) {
        return categorias.modificar(id, datos);
    }

    @PostMapping("/categorias-movimiento/{id}/archivo")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Archivar o recuperar una categoría", description = "404; 409 categoria_sistema.")
    public CategoriaMovimientoVista archivarCategoria(@PathVariable UUID id, @Valid @RequestBody DatosArchivo datos) {
        return categorias.archivar(id, datos.archivada());
    }

    // --- Movimientos ------------------------------------------------------------------------------

    @GetMapping("/movimientos")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Libro de ingresos y gastos",
            description = "50 por página, del más reciente al más antiguo, con los totales del filtro. Sin ejercicio, el actual. origen: MANUAL o AUTOMATICO.")
    public PaginaMovimientos movimientos(@RequestParam(required = false) Integer ejercicio,
            @RequestParam(required = false) UUID cuenta, @RequestParam(required = false) TipoMovimiento tipo,
            @RequestParam(required = false) UUID categoria, @RequestParam(required = false) String origen,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(required = false) String q, @RequestParam(defaultValue = "0") int pagina) {
        return libro.listar(new LibroService.Filtro(ejercicio, cuenta, tipo, categoria, origen, desde, hasta, q), pagina);
    }

    @GetMapping("/movimientos/{id}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Un movimiento", description = "404 si no es de la entidad activa.")
    public MovimientoVista movimiento(@PathVariable UUID id) {
        return libro.detalle(id);
    }

    @PostMapping("/movimientos")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Nuevo ingreso, gasto o traspaso",
            description = "409 ejercicio_cerrado; 422 cuenta_no_valida, categoria_no_valida o validacion.")
    public MovimientoVista crearMovimiento(@Valid @RequestBody DatosMovimiento datos) {
        return libro.crear(datos);
    }

    @PutMapping("/movimientos/{id}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar un movimiento manual",
            description = "404; 409 movimiento_automatico, ejercicio_cerrado o conflicto; 422.")
    public MovimientoVista modificarMovimiento(@PathVariable UUID id, @Valid @RequestBody DatosMovimiento datos) {
        return libro.modificar(id, datos);
    }

    @DeleteMapping("/movimientos/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar un movimiento manual", description = "404; 409 movimiento_automatico, ejercicio_cerrado o conflicto.")
    public void borrarMovimiento(@PathVariable UUID id, @RequestParam(required = false) Long version) {
        libro.borrar(id, version);
    }

    // --- Ejercicios -------------------------------------------------------------------------------

    @GetMapping("/ejercicios")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Ejercicios con resultado y saldos", description = "Del más reciente al más antiguo; incluye el actual.")
    public List<EjercicioVista> ejercicios() {
        return ejercicios.listar();
    }

    @GetMapping("/ejercicios/{ejercicio}")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.VER)
    @Operation(summary = "Un ejercicio con su resultado y los saldos por cuenta", description = "404 si no se ha usado.")
    public EjercicioVista ejercicio(@PathVariable int ejercicio) {
        return ejercicios.detalle(ejercicio);
    }

    @PostMapping("/ejercicios/{ejercicio}/cierre")
    @RequierePermiso(modulo = Modulo.TESORERIA, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cerrar un ejercicio (no se deshace)",
            description = "Con la confirmación escrita «CERRAR 2025». 404; 409 ejercicio_no_terminado, ejercicio_anterior_abierto o ejercicio_cerrado; 422 confirmacion_incorrecta.")
    public EjercicioVista cerrar(@PathVariable int ejercicio, @Valid @RequestBody DatosCierre datos) {
        return ejercicios.cerrar(ejercicio, datos.confirmacion());
    }
}

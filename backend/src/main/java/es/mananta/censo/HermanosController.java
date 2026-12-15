package es.mananta.censo;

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

import es.mananta.acceso.api.AccesoHermano;
import es.mananta.acceso.api.InvitacionResumen;
import es.mananta.censo.api.DatosHermano;
import es.mananta.censo.api.FichaHermano;
import es.mananta.censo.api.PaginaHermanos;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Fichas de hermano de la entidad activa (S15). */
@RestController
@RequestMapping("/api/censo/hermanos")
@Tag(name = "Censo: hermanos", description = "Fichas del censo de la entidad activa")
class HermanosController {

    private final HermanoService hermanos;

    HermanosController(HermanoService hermanos) {
        this.hermanos = hermanos;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver el censo",
            description = "Por número, de 50 en 50. «buscar» admite un DNI o NIE completo, un número o parte del nombre.")
    public PaginaHermanos listar(@RequestParam(required = false) @Size(max = 100) String buscar,
            @RequestParam(defaultValue = "0") int pagina) {
        return hermanos.listar(buscar, pagina);
    }

    @GetMapping("/siguiente-numero")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Siguiente número libre", description = "El mayor número de la entidad más uno.")
    public SiguienteNumero siguienteNumero() {
        return new SiguienteNumero(hermanos.siguienteNumero());
    }

    @GetMapping("/{id}")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver una ficha",
            description = "Con el IBAN enmascarado y el acceso vinculado. Queda en la auditoría. 404 si no es de la entidad.")
    public FichaHermano ver(@PathVariable UUID id) {
        return hermanos.ficha(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Dar de alta una ficha",
            description = "Sin número, toma el siguiente libre. 409 numero_duplicado o dni_duplicado.")
    public FichaHermano crear(@Valid @RequestBody DatosHermano datos) {
        return hermanos.crear(datos);
    }

    @PutMapping("/{id}")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar una ficha",
            description = "El IBAN solo cambia si se envía uno nuevo o quitarIban. 409 numero_duplicado o dni_duplicado.")
    public FichaHermano cambiar(@PathVariable UUID id, @Valid @RequestBody DatosHermano datos) {
        return hermanos.actualizar(id, datos);
    }

    @PostMapping("/{id}/acceso")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Dar acceso a la aplicación",
            description = "Invita al correo de la ficha («Hermano» si no se indican perfiles). Exige además "
                    + "ACCESOS:EDITAR. 409 ficha_ya_vinculada, invitacion_duplicada o ya_tiene_acceso.")
    public InvitacionResumen darAcceso(@PathVariable UUID id, @Valid @RequestBody(required = false) Perfiles cuerpo) {
        return hermanos.darAcceso(id, cuerpo == null ? null : cuerpo.perfiles());
    }

    @PutMapping("/{id}/acceso")
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Vincular con una persona que ya tiene acceso",
            description = "Exige además ACCESOS:EDITAR. 404 si la persona no es de la entidad; 409 ficha_ya_vinculada.")
    public AccesoHermano vincular(@PathVariable UUID id, @Valid @RequestBody Vinculo cuerpo) {
        return hermanos.vincular(id, cuerpo.membresiaId());
    }

    @DeleteMapping("/{id}/acceso")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Desvincular el acceso",
            description = "La persona conserva su acceso y sus perfiles. Exige además ACCESOS:EDITAR.")
    public void desvincular(@PathVariable UUID id) {
        hermanos.desvincular(id);
    }

    record SiguienteNumero(int numero) {
    }

    record Perfiles(@Size(max = 20) List<@NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{0,39}$") String> perfiles) {
    }

    record Vinculo(@NotNull UUID membresiaId) {
    }
}

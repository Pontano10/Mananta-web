package es.mananta.acceso;

import java.util.Map;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.acceso.api.FilaPermisos;
import es.mananta.acceso.api.MatrizPermisos;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Matriz de permisos de la entidad activa (S12, ADR-0004): qué ve y qué edita cada perfil. */
@RestController
@RequestMapping("/api/entidad/permisos")
@Tag(name = "Entidad: permisos", description = "Matriz perfil × módulo × nivel de la entidad activa")
class PermisosController {

    private final MatrizPermisosService matriz;

    PermisosController(MatrizPermisosService matriz) {
        this.matriz = matriz;
    }

    @GetMapping
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver la matriz de permisos",
            description = "Módulos en orden y una fila por perfil; un módulo que no aparece en la fila es NINGUNO.")
    public MatrizPermisos ver() {
        return matriz.matriz();
    }

    @PutMapping("/{perfilId}")
    @RequierePermiso(modulo = Modulo.ACCESOS, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Guardar la fila de un perfil",
            description = "Sustituye la fila completa ({\"permisos\": {\"TESORERIA\": \"VER\"}}); lo que no viene queda "
                    + "en NINGUNO. 404 si el perfil no es de la entidad; 422 si un módulo o nivel no existe o se "
                    + "intenta quitar un permiso fijo del Administrador. Se aplica en la siguiente petición.")
    public FilaPermisos guardar(@PathVariable UUID perfilId, @Valid @RequestBody Fila cuerpo) {
        return matriz.guardarFila(perfilId, cuerpo.permisos());
    }

    record Fila(@NotNull @Size(max = 50) Map<@NotNull String, @NotNull String> permisos) {
    }
}

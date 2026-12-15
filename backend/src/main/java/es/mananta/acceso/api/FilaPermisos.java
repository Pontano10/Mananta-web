package es.mananta.acceso.api;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;

/**
 * Fila de la matriz de permisos: lo que un perfil ve y edita en cada módulo (S12).
 *
 * @param permisos nivel en cada módulo; un módulo que no aparece es {@code NINGUNO}
 * @param fijos    módulos cuyo nivel es fijo y no se puede bajar (los del Administrador)
 */
public record FilaPermisos(
        UUID id,
        String codigo,
        String nombre,
        TipoPerfil tipo,
        Map<Modulo, NivelPermiso> permisos,
        Set<Modulo> fijos) {
}

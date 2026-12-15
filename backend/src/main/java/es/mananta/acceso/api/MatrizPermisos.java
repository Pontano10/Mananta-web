package es.mananta.acceso.api;

import java.util.List;

import es.mananta.comun.seguridad.Modulo;

/**
 * Matriz de permisos de la entidad activa (S12): módulos en el orden de presentación y una fila por perfil
 * (primero los base, después los cargos y al final los personalizados).
 */
public record MatrizPermisos(List<Modulo> modulos, List<FilaPermisos> perfiles) {
}

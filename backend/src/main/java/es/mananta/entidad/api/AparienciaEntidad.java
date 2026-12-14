package es.mananta.entidad.api;

import java.util.List;

/**
 * Lo que la interfaz necesita para pintar la entidad activa (S10): colores, logotipo y módulos
 * opcionales activos.
 *
 * @param logoUrl    ruta del logotipo en la API (cambia al cambiar el logotipo), o {@code null}
 * @param nombreSede nombre propio de la sede (S11), o {@code null} para usar el del tipo
 */
public record AparienciaEntidad(
        String colorPrimario,
        String colorSecundario,
        String logoUrl,
        List<ModuloOpcional> modulos,
        String nombreSede) {
}

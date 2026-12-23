package es.mananta.entidad.api;

import java.util.List;

/**
 * Datos de la cláusula informativa de protección de datos (RGPD art. 13) de la entidad activa (S44). El texto lo
 * compone el frontend con sus ficheros de traducción.
 *
 * @param responsable        nombre de la entidad, responsable del tratamiento
 * @param cif                CIF de la entidad, si lo tiene
 * @param domicilio          domicilio de la entidad, si lo tiene
 * @param contacto           correo de contacto de la entidad para ejercer los derechos, si lo tiene
 * @param tipo               tipo de entidad (en una cofradía la pertenencia puede revelar creencias religiosas)
 * @param modulosOpcionales  módulos opcionales que la entidad usa
 * @param encargado          nombre del encargado del tratamiento (Mananta)
 * @param contactoEncargado  contacto del encargado, si se ha configurado
 */
public record ClausulaPrivacidad(String responsable, String cif, String domicilio, String contacto, TipoEntidad tipo,
        List<ModuloOpcional> modulosOpcionales, String encargado, String contactoEncargado) {
}

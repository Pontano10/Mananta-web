package es.mananta.donativos.api;

/**
 * Configuración del certificado de la entidad activa. Sin guardar todavía, los campos van a {@code null} salvo el
 * destino por defecto. {@code completa}: se pueden generar certificados (también exige el CIF de la entidad).
 */
public record ConfiguracionDonativos(RegimenDonativos regimen, String destino, String localidadFirma,
        String firmanteNombre, String firmanteCargo, boolean cifEntidad, boolean completa, long version) {
}

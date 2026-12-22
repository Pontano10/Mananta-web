package es.mananta.donativos.api;

/**
 * Configuración del certificado de la entidad activa. Sin guardar todavía, los campos van a {@code null} salvo el
 * destino por defecto. {@code completa}: se pueden generar certificados (también exige el CIF de la entidad).
 * Persona de contacto y teléfono: los del declarante en el modelo 182 (S42), opcionales.
 */
public record ConfiguracionDonativos(RegimenDonativos regimen, String destino, String localidadFirma,
        String firmanteNombre, String firmanteCargo, String contactoNombre, String contactoTelefono, boolean cifEntidad,
        boolean completa, long version) {
}

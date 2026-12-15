package es.mananta.censo.api;

import java.util.List;

/**
 * Resumen del inicio del portal (S20). Sin ficha vinculada, {@code ficha} es {@code null} y el resto va
 * vacío. Anuncios, eventos y recibos los añaden sus *slices* (S21, S22, S32).
 *
 * @param ficha        quién soy en el censo
 * @param pagador      quién paga mis cuotas, si no las pago yo
 * @param dependientes hermanos activos de los que soy pagador
 * @param solicitud    mi última solicitud de cambio de datos, si hay alguna
 */
public record InicioPortal(PersonaPortal ficha, PersonaPortal pagador, List<PersonaPortal> dependientes,
        SolicitudPortal solicitud) {
}

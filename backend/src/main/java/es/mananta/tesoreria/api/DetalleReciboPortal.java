package es.mananta.tesoreria.api;

import java.util.List;

/** Un recibo del portal con sus pagos vigentes (S32). */
public record DetalleReciboPortal(ReciboPortal recibo, List<PagoPortal> pagos) {
}

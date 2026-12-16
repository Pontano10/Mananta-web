package es.mananta.tesoreria.api;

import java.util.List;

/** Un recibo con todos sus cobros (vigentes y anulados). */
public record DetalleRecibo(ReciboVista recibo, List<CobroVista> cobros, String anulacionMotivo) {
}

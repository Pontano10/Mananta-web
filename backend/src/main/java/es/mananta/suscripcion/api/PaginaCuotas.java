package es.mananta.suscripcion.api;

import java.util.List;

/** Página de cuotas mensuales (S39). */
public record PaginaCuotas(List<CuotaEntidad> elementos, long total, int pagina, int tamano) {
}

package es.mananta.donativos.api;

import java.math.BigDecimal;
import java.util.List;

/** Una página de donativos (más recientes primero) y el total de los vigentes del filtro. */
public record PaginaDonativos(List<DonativoVista> elementos, int pagina, int tamano, long total,
        BigDecimal importeVigente) {
}

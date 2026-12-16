package es.mananta.tesoreria.api;

import java.util.List;

public record PaginaCuotasExtra(List<ResumenCuotaExtra> elementos, int pagina, int tamano, long total) {
}

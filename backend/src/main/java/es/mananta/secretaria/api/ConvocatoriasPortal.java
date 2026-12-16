package es.mananta.secretaria.api;

import java.util.List;

/** Mis convocatorias (S24): las próximas, de la más cercana a la más lejana, y las 20 últimas pasadas. */
public record ConvocatoriasPortal(List<ConvocatoriaPortal> proximas, List<ConvocatoriaPortal> pasadas) {
}

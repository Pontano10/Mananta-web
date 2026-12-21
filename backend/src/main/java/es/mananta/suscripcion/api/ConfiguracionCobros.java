package es.mananta.suscripcion.api;

import java.time.LocalDate;
import java.time.YearMonth;

/** Valores propuestos para una remesa nueva de Mananta y si ya están los datos del acreedor (S39). */
public record ConfiguracionCobros(YearMonth mesSugerido, YearMonth mesMaximo, LocalDate fechaMinima,
        LocalDate fechaSugerida, boolean acreedorCompleto) {
}

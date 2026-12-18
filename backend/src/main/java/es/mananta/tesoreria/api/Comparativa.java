package es.mananta.tesoreria.api;

import java.util.List;

/** Comparativa de hasta 5 ejercicios seguidos (S35), del más antiguo al más reciente. */
public record Comparativa(List<ColumnaComparativa> ejercicios, List<FilaComparativa> ingresos,
        List<FilaComparativa> gastos) {
}

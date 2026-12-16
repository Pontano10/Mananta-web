package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import es.mananta.entidad.api.InicioEjercicio;
import es.mananta.tesoreria.api.Fraccionamiento;

/**
 * Cálculo puro de ejercicios, plazos, reparto de céntimos y prorrateo (S27). Sin acceso a datos, para
 * poder probarlo a fondo.
 */
final class CalendarioCuotas {

    private CalendarioCuotas() {
    }

    /** Un plazo de cobro dentro del ejercicio; {@code mesInicio} cuenta de 1 a 12 desde el inicio del ejercicio. */
    record Plazo(int numero, int total, int mesInicio, LocalDate inicio, LocalDate fin, int meses) {
    }

    /** Importe de un plazo para un hermano concreto. */
    record Importe(BigDecimal importe, boolean prorrateado) {
    }

    static LocalDate inicio(int ejercicio, InicioEjercicio inicio) {
        LocalDate primero = LocalDate.of(ejercicio, inicio.mes(), 1);
        return primero.withDayOfMonth(Math.min(inicio.dia(), primero.lengthOfMonth()));
    }

    static LocalDate fin(int ejercicio, InicioEjercicio inicio) {
        return inicio(ejercicio, inicio).plusYears(1).minusDays(1);
    }

    /** Año en que empieza el ejercicio que contiene {@code fecha}. */
    static int ejercicioDe(LocalDate fecha, InicioEjercicio inicio) {
        return inicio(fecha.getYear(), inicio).isAfter(fecha) ? fecha.getYear() - 1 : fecha.getYear();
    }

    static String etiqueta(int ejercicio, InicioEjercicio inicio) {
        return inicio.mes() == 1 && inicio.dia() == 1 ? String.valueOf(ejercicio) : ejercicio + "/" + (ejercicio + 1);
    }

    static List<Plazo> plazos(Fraccionamiento fraccionamiento, int ejercicio, InicioEjercicio inicio) {
        LocalDate comienzo = inicio(ejercicio, inicio);
        List<Plazo> plazos = new ArrayList<>();
        int meses = fraccionamiento.mesesPlazo();
        for (int n = 1; n <= fraccionamiento.plazos(); n++) {
            int mesInicio = (n - 1) * meses + 1;
            LocalDate desde = comienzo.plusMonths(mesInicio - 1L);
            LocalDate hasta = comienzo.plusMonths(mesInicio - 1L + meses).minusDays(1);
            plazos.add(new Plazo(n, fraccionamiento.plazos(), mesInicio, desde, hasta, meses));
        }
        return plazos;
    }

    /** Cuota de un plazo sin prorrateo: la anual entre los plazos, con los céntimos que sobren en el último. */
    static BigDecimal importePlazo(BigDecimal anual, Fraccionamiento fraccionamiento, int numeroPlazo) {
        return repartir(anual, fraccionamiento.plazos(), numeroPlazo);
    }

    /** Reparte {@code total} en {@code n} plazos iguales a céntimos; el último lleva lo que sobre (S28). */
    static BigDecimal repartir(BigDecimal total, int n, int numeroPlazo) {
        BigDecimal anual = total;
        BigDecimal base = anual.divide(BigDecimal.valueOf(n), 2, RoundingMode.DOWN);
        if (numeroPlazo < n) {
            return base;
        }
        return anual.subtract(base.multiply(BigDecimal.valueOf(n - 1L)));
    }

    /**
     * Importe del plazo para un hermano dado de alta en {@code alta}, o {@code null} si el plazo termina
     * antes del alta (no se cobra). Con prorrateo, el plazo en que cae el alta se cobra por los meses que
     * quedan, contando el del alta.
     */
    static Importe importe(BigDecimal anual, Fraccionamiento fraccionamiento, Plazo plazo, LocalDate alta,
            boolean prorrateo) {
        if (alta.isAfter(plazo.fin())) {
            return null;
        }
        BigDecimal completo = importePlazo(anual, fraccionamiento, plazo.numero());
        if (!prorrateo || !alta.isAfter(plazo.inicio()) || plazo.meses() == 1) {
            return new Importe(completo, false);
        }
        long transcurridos = ChronoUnit.MONTHS.between(plazo.inicio().withDayOfMonth(1), alta.withDayOfMonth(1));
        long restantes = Math.max(1, plazo.meses() - transcurridos);
        if (restantes >= plazo.meses()) {
            return new Importe(completo, false);
        }
        BigDecimal parte = completo.multiply(BigDecimal.valueOf(restantes))
                .divide(BigDecimal.valueOf(plazo.meses()), 2, RoundingMode.HALF_UP);
        return new Importe(parte, true);
    }

    static String concepto(Plazo plazo, int ejercicio, InicioEjercicio inicio) {
        String base = "Cuota ordinaria " + etiqueta(ejercicio, inicio);
        return plazo.total() == 1 ? base : base + ", plazo " + plazo.numero() + " de " + plazo.total();
    }
}

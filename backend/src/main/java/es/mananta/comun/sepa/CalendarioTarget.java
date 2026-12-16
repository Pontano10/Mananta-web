package es.mananta.comun.sepa;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.Set;

/**
 * Días hábiles del sistema TARGET2/T2, que rigen los adeudos SEPA: todos menos sábados, domingos, 1 de enero,
 * Viernes Santo, Lunes de Pascua, 1 de mayo, 25 y 26 de diciembre (S30).
 */
public final class CalendarioTarget {

    private static final Set<MonthDay> FIJOS = Set.of(MonthDay.of(1, 1), MonthDay.of(5, 1), MonthDay.of(12, 25),
            MonthDay.of(12, 26));

    private CalendarioTarget() {
    }

    public static boolean esHabil(LocalDate dia) {
        if (dia.getDayOfWeek() == DayOfWeek.SATURDAY || dia.getDayOfWeek() == DayOfWeek.SUNDAY
                || FIJOS.contains(MonthDay.from(dia))) {
            return false;
        }
        LocalDate pascua = domingoDePascua(dia.getYear());
        return !dia.equals(pascua.minusDays(2)) && !dia.equals(pascua.plusDays(1));
    }

    /** El propio día si es hábil o el siguiente que lo sea. */
    public static LocalDate habilDesde(LocalDate dia) {
        LocalDate d = dia;
        while (!esHabil(d)) {
            d = d.plusDays(1);
        }
        return d;
    }

    /** El día hábil que queda {@code dias} hábiles después de {@code desde} (sin contar {@code desde}). */
    public static LocalDate sumarHabiles(LocalDate desde, int dias) {
        LocalDate d = desde;
        for (int n = 0; n < dias;) {
            d = d.plusDays(1);
            if (esHabil(d)) {
                n++;
            }
        }
        return d;
    }

    /** Domingo de Pascua (calendario gregoriano, algoritmo anónimo de Meeus/Jones/Butcher). */
    static LocalDate domingoDePascua(int anio) {
        int a = anio % 19;
        int b = anio / 100;
        int c = anio % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int mes = (h + l - 7 * m + 114) / 31;
        int dia = ((h + l - 7 * m + 114) % 31) + 1;
        return LocalDate.of(anio, mes, dia);
    }
}

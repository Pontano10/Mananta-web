package es.mananta.censo;

import java.time.LocalDate;
import java.time.Period;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;

import es.mananta.censo.api.AntiguedadHermano;
import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.MotivoBaja;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.entidad.api.ReglaAntiguedad;

/**
 * Reglas del historial de altas y bajas y cálculo de la antigüedad (S16), sin base de datos.
 *
 * <p>La antigüedad se guarda como una <em>fecha equivalente</em> {@code desde}: la antigüedad es el
 * tiempo de {@code desde} a hoy (o a la fecha de la baja, si está de baja). Con la suma de periodos,
 * {@code desde} se adelanta tantos días como duró cada periodo anterior, así no cambia con el paso del
 * tiempo y sirve para ordenar.
 */
final class CalculoAntiguedad {

    /** Un periodo: alta, baja (o {@code null} si está abierto) y motivo de la baja. */
    record Tramo(LocalDate alta, LocalDate baja, MotivoBaja motivo) {
    }

    /** Lo que el historial dice de la ficha. */
    record Resultado(EstadoHermano estado, LocalDate ultimaAlta, LocalDate ultimaBaja, LocalDate desde) {
    }

    private CalculoAntiguedad() {
    }

    /**
     * Comprueba que el historial es coherente: al menos un periodo, solo el último abierto, sin solapes
     * (cada alta posterior a la baja anterior), ninguna fecha futura ni anterior al nacimiento, cada
     * baja con su motivo y el fallecimiento solo en el último. {@code 422} con el campo afectado.
     */
    static void validar(List<Tramo> tramos, LocalDate nacimiento, LocalDate hoy) {
        if (tramos.isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("periodos", "Tiene que quedar al menos un periodo de alta.");
        }
        List<Tramo> orden = ordenados(tramos);
        for (int i = 0; i < orden.size(); i++) {
            Tramo t = orden.get(i);
            boolean ultimo = i == orden.size() - 1;
            if (t.alta().isAfter(hoy)) {
                throw ExcepcionNegocio.campoInvalido("fechaAlta", "La fecha de alta no puede ser futura.");
            }
            if (nacimiento != null && t.alta().isBefore(nacimiento)) {
                throw ExcepcionNegocio.campoInvalido("fechaAlta", "La fecha de alta no puede ser anterior al nacimiento.");
            }
            if (t.baja() == null) {
                if (!ultimo) {
                    throw ExcepcionNegocio.campoInvalido("fechaBaja",
                            "Solo el periodo más reciente puede seguir abierto: falta la fecha de baja.");
                }
            } else {
                if (t.baja().isAfter(hoy)) {
                    throw ExcepcionNegocio.campoInvalido("fechaBaja", "La fecha de baja no puede ser futura.");
                }
                if (t.baja().isBefore(t.alta())) {
                    throw ExcepcionNegocio.campoInvalido("fechaBaja",
                            "La fecha de baja no puede ser anterior a la de alta.");
                }
                if (t.motivo() == null) {
                    throw ExcepcionNegocio.campoInvalido("motivoBaja", "Indica el motivo de la baja.");
                }
                if (t.motivo() == MotivoBaja.FALLECIMIENTO && !ultimo) {
                    throw ExcepcionNegocio.campoInvalido("motivoBaja",
                            "Después de una baja por fallecimiento no puede haber otro periodo.");
                }
            }
            if (i > 0) {
                Tramo anterior = orden.get(i - 1);
                if (anterior.baja() == null || !t.alta().isAfter(anterior.baja())) {
                    throw ExcepcionNegocio.campoInvalido("fechaAlta",
                            "Los periodos se solapan: cada alta tiene que ser posterior a la baja anterior.");
                }
            }
        }
    }

    /** Estado, última alta y baja y fecha equivalente de antigüedad según la regla. */
    static Resultado calcular(List<Tramo> tramos, ReglaAntiguedad regla) {
        List<Tramo> orden = ordenados(tramos);
        Tramo ultimo = orden.getLast();
        boolean activo = ultimo.baja() == null;
        LocalDate desde = switch (regla) {
            case PERIODO_ACTUAL -> ultimo.alta();
            case PRIMERA_ALTA -> orden.getFirst().alta();
            case SUMA_PERIODOS -> {
                long diasAnteriores = orden.subList(0, orden.size() - 1).stream()
                        .mapToLong(t -> ChronoUnit.DAYS.between(t.alta(), t.baja()))
                        .sum();
                yield ultimo.alta().minusDays(diasAnteriores);
            }
        };
        return new Resultado(activo ? EstadoHermano.ACTIVO : EstadoHermano.BAJA, ultimo.alta(),
                activo ? null : ultimo.baja(), desde);
    }

    /** Años y meses completos desde {@code desde} hasta hoy o, si está de baja, hasta la baja. */
    static AntiguedadHermano antiguedad(LocalDate desde, LocalDate fechaBaja, LocalDate hoy) {
        LocalDate hasta = fechaBaja != null ? fechaBaja : hoy;
        Period p = hasta.isBefore(desde) ? Period.ZERO : Period.between(desde, hasta);
        return new AntiguedadHermano(desde, p.getYears(), p.getMonths());
    }

    private static List<Tramo> ordenados(List<Tramo> tramos) {
        return tramos.stream().sorted(Comparator.comparing(Tramo::alta)).toList();
    }
}

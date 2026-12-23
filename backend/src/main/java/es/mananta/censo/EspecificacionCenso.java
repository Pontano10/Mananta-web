package es.mananta.censo;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.jpa.domain.Specification;

import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.FiltroCenso;
import es.mananta.censo.api.FiltroEstado;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

/**
 * Traduce un {@link FiltroCenso} a una consulta sobre las fichas (S19). La lista, la exportación a Excel,
 * el listado PDF y las etiquetas usan esta misma consulta, siempre bajo el filtro común de entidad
 * (ADR-0003): así el mismo filtro devuelve los mismos hermanos en todas partes.
 *
 * <p>La edad se traduce a un intervalo de fechas de nacimiento (aprovecha índices). La antigüedad se
 * calcula como en la ficha ({@link CalculoAntiguedad}): años cumplidos de {@code fecha_antiguedad} a hoy, o
 * a la fecha de baja si está de baja; en PostgreSQL con {@code age()}, que cuenta los años igual que
 * {@link java.time.Period}.
 */
final class EspecificacionCenso {

    private EspecificacionCenso() {
    }

    /**
     * @param filtro      filtros ya validados
     * @param dniHuella   huella del texto buscado si es un DNI o NIE válido; si no, {@code null}
     * @param numero      número buscado, o {@code -1}
     * @param hoy         fecha de hoy en Madrid
     * @param incluidas   si no es {@code null}, solo estas fichas (filtro de acceso «con acceso» o «pendiente»)
     * @param excluidas   si no es {@code null}, ninguna de estas fichas (filtro «sin acceso»)
     */
    static Specification<Hermano> de(FiltroCenso filtro, String dniHuella, int numero, LocalDate hoy,
            Set<UUID> incluidas, Set<UUID> excluidas) {
        return (raiz, consulta, cb) -> {
            List<Predicate> condiciones = new ArrayList<>();
            // Las fichas suprimidas (S44) no salen en el censo, los listados ni la exportación.
            condiciones.add(cb.isNull(raiz.get("suprimidoEl")));
            if (!filtro.buscar().isEmpty()) {
                if (dniHuella != null) {
                    condiciones.add(cb.equal(raiz.get("dniHuella"), dniHuella));
                } else {
                    String patron = "%" + escaparLike(Hermano.paraBuscar(filtro.buscar())) + "%";
                    condiciones.add(cb.or(cb.like(raiz.get("nombreBusqueda"), patron, '!'),
                            cb.equal(raiz.get("numero"), numero)));
                }
            }
            if (filtro.estado() != FiltroEstado.TODOS) {
                condiciones.add(cb.equal(raiz.get("estado"), EstadoHermano.valueOf(filtro.estado().name())));
            }
            if (filtro.categoria() != null) {
                condiciones.add(cb.equal(raiz.get("categoriaCuotaId"), filtro.categoria()));
            }
            Expression<LocalDate> nacimiento = raiz.get("fechaNacimiento");
            if (filtro.edadDesde() != null) {
                condiciones.add(cb.lessThanOrEqualTo(nacimiento, hoy.minusYears(filtro.edadDesde())));
            }
            if (filtro.edadHasta() != null) {
                condiciones.add(cb.greaterThan(nacimiento, hoy.minusYears(filtro.edadHasta() + 1L)));
            }
            if (filtro.antiguedadDesde() != null || filtro.antiguedadHasta() != null) {
                Expression<Integer> anios = aniosAntiguedad(raiz, cb, hoy);
                if (filtro.antiguedadDesde() != null) {
                    condiciones.add(cb.greaterThanOrEqualTo(anios, filtro.antiguedadDesde()));
                }
                if (filtro.antiguedadHasta() != null) {
                    condiciones.add(cb.lessThanOrEqualTo(anios, filtro.antiguedadHasta()));
                }
            }
            if (incluidas != null) {
                condiciones.add(incluidas.isEmpty() ? cb.disjunction() : raiz.get("id").in(incluidas));
            }
            if (excluidas != null && !excluidas.isEmpty()) {
                condiciones.add(cb.not(raiz.get("id").in(excluidas)));
            }
            return cb.and(condiciones.toArray(Predicate[]::new));
        };
    }

    /** Años cumplidos de antigüedad: de {@code fecha_antiguedad} a la baja o a hoy. */
    private static Expression<Integer> aniosAntiguedad(Root<Hermano> raiz, CriteriaBuilder cb, LocalDate hoy) {
        Expression<LocalDate> hasta = cb.coalesce(raiz.<LocalDate>get("fechaBaja"), cb.literal(hoy));
        Expression<Object> edad = cb.function("age", Object.class, hasta, raiz.get("fechaAntiguedad"));
        return cb.function("date_part", Integer.class, cb.literal("year"), edad);
    }

    static String escaparLike(String texto) {
        return texto.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}

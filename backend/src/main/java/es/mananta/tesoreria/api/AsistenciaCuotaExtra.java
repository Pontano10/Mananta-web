package es.mananta.tesoreria.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * La convocatoria de una cuota cobrada por asistencia (S49) y quién queda fuera.
 *
 * @param celebrada    si la lista de asistencia está cerrada (solo entonces se emite)
 * @param presentes    presentes con ficha
 * @param sinFicha     presentes sin ficha (solo acceso): no se les puede cobrar
 * @param deBaja       presentes con ficha que no están de alta
 * @param otraCategoria presentes de alta fuera de las categorías elegidas
 * @param faltantes    emitida: presentes que cumplen y no tienen recibo (por ejemplo, tras corregir la lista)
 * @param cobrados     emitida: hermanos de la cuota sin nada pendiente en ella (cobrados o anulados)
 * @param enRemesa     emitida: hermanos con algún recibo de la cuota en una remesa (no se cobran en mano)
 */
public record AsistenciaCuotaExtra(UUID convocatoriaId, String titulo, LocalDate fecha, boolean celebrada,
        int presentes, int sinFicha, int deBaja, int otraCategoria, List<HermanoCuotaExtra> faltantes,
        List<UUID> cobrados, List<UUID> enRemesa) {

}

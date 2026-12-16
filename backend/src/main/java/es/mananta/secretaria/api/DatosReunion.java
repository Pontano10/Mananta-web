package es.mananta.secretaria.api;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import es.mananta.entidad.api.TipoEntidad;

/**
 * Datos de la reunión que recoge un acta (S25): de la convocatoria y de la entidad. En un borrador se leen al
 * momento; al aprobar el acta se congelan y ya no cambian aunque cambie la entidad o la convocatoria.
 *
 * @param asistentes nombres de los presentes (vacío si el acta no incluye la lista)
 * @param excusadosNombres nombres de los excusados (vacío si el acta no incluye la lista)
 */
public record DatosReunion(
        String entidad,
        String cif,
        TipoEntidad tipoEntidad,
        String tipoActo,
        String convocatoria,
        LocalDate fecha,
        LocalTime horaPrimera,
        LocalTime horaSegunda,
        String lugar,
        List<String> puntos,
        int convocados,
        int presentes,
        int excusados,
        ResultadoQuorum quorum,
        List<String> asistentes,
        List<String> excusadosNombres) {
}

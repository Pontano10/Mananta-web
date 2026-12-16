package es.mananta.secretaria.api;

/**
 * Quórum de una convocatoria (S24). {@code quorumPrimera} nulo = mitad más uno. {@code requeridosSegunda}
 * es nulo si no hay segunda convocatoria.
 */
public record QuorumVista(
        int convocados,
        int presentes,
        int excusados,
        Integer quorumPrimera,
        int quorumSegunda,
        int requeridosPrimera,
        Integer requeridosSegunda,
        ResultadoQuorum resultado) {
}

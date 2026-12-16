package es.mananta.secretaria;

import es.mananta.secretaria.api.QuorumVista;
import es.mananta.secretaria.api.ResultadoQuorum;

/**
 * Quórum de una convocatoria (S24). En primera, sin porcentaje, hace falta la mitad más uno de los
 * convocados; con porcentaje, ese porcentaje redondeado hacia arriba. En segunda (si la hay), el porcentaje
 * de segunda, y siempre al menos una persona presente.
 */
final class CalculoQuorum {

    private CalculoQuorum() {
    }

    static int requeridos(int convocados, Integer porcentaje) {
        if (porcentaje == null) {
            return convocados / 2 + 1;
        }
        return (int) Math.ceil(convocados * porcentaje / 100.0);
    }

    static QuorumVista calcular(int convocados, int presentes, int excusados, Integer quorumPrimera,
            int quorumSegunda, boolean conSegunda) {
        int enPrimera = Math.max(requeridos(convocados, quorumPrimera), 1);
        Integer enSegunda = conSegunda ? Math.max(requeridos(convocados, quorumSegunda), 1) : null;
        ResultadoQuorum resultado;
        if (presentes >= enPrimera) {
            resultado = ResultadoQuorum.PRIMERA;
        } else if (enSegunda != null && presentes >= enSegunda) {
            resultado = ResultadoQuorum.SEGUNDA;
        } else {
            resultado = ResultadoQuorum.SIN_QUORUM;
        }
        return new QuorumVista(convocados, presentes, excusados, quorumPrimera, quorumSegunda, enPrimera, enSegunda,
                resultado);
    }
}

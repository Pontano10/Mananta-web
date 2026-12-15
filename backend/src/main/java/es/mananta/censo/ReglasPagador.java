package es.mananta.censo;

import java.util.UUID;

import es.mananta.censo.api.EstadoHermano;
import es.mananta.comun.error.ExcepcionNegocio;

/**
 * Reglas del pagador (S17, decisión D-S17-1). El pagador es otro hermano activo de la misma entidad que
 * se paga a sí mismo, y quien paga las cuotas de otros no puede tener pagador. Así no hay cadenas ni,
 * por tanto, ciclos: el cargo va siempre a la cuenta de quien firma el mandato.
 */
final class ReglasPagador {

    static final String CAMPO = "pagadorId";

    private ReglasPagador() {
    }

    /**
     * Comprueba la asignación; {@code 422 validacion} en {@code pagadorId} si no se puede.
     *
     * @param hermano            ficha que recibe el pagador
     * @param hermanoPagaAOtros  si alguna otra ficha tiene ya a {@code hermano} como pagador
     * @param pagador            ficha propuesta como pagador
     * @param estadoPagador      estado actual del pagador
     * @param pagadorDelPagador  pagador actual del pagador propuesto, o {@code null}
     */
    static void comprobar(UUID hermano, boolean hermanoPagaAOtros, UUID pagador, EstadoHermano estadoPagador,
            UUID pagadorDelPagador) {
        if (pagador.equals(hermano)) {
            throw ExcepcionNegocio.campoInvalido(CAMPO, "Un hermano no puede ser su propio pagador.");
        }
        if (estadoPagador != EstadoHermano.ACTIVO) {
            throw ExcepcionNegocio.campoInvalido(CAMPO, "El pagador tiene que ser un hermano de alta.");
        }
        if (pagadorDelPagador != null) {
            throw ExcepcionNegocio.campoInvalido(CAMPO,
                    "Ese hermano ya tiene a otro como pagador: el pagador tiene que pagar sus propias cuotas.");
        }
        if (hermanoPagaAOtros) {
            throw ExcepcionNegocio.campoInvalido(CAMPO,
                    "Este hermano paga las cuotas de otros, así que no puede tener pagador.");
        }
    }
}

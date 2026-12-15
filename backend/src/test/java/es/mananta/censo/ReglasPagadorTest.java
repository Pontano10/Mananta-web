package es.mananta.censo;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import es.mananta.censo.api.EstadoHermano;
import es.mananta.comun.error.ExcepcionNegocio;

/** Reglas del pagador (S17, D-S17-1): sin ciclos ni cadenas. */
class ReglasPagadorTest {

    private final UUID hijo = UUID.randomUUID();
    private final UUID madre = UUID.randomUUID();
    private final UUID abuela = UUID.randomUUID();

    @Test
    void unHermanoActivoQueSePagaASiMismoPuedeSerPagador() {
        assertThatCode(() -> ReglasPagador.comprobar(hijo, false, madre, EstadoHermano.ACTIVO, null))
                .doesNotThrowAnyException();
    }

    @Test
    void nadieEsSuPropioPagador() {
        assertThatThrownBy(() -> ReglasPagador.comprobar(hijo, false, hijo, EstadoHermano.ACTIVO, null))
                .isInstanceOf(ExcepcionNegocio.class).hasMessageContaining("propio pagador");
    }

    @Test
    void elPagadorTieneQueEstarDeAlta() {
        assertThatThrownBy(() -> ReglasPagador.comprobar(hijo, false, madre, EstadoHermano.BAJA, null))
                .isInstanceOf(ExcepcionNegocio.class).hasMessageContaining("de alta");
    }

    @Test
    void sinCadenasElPagadorNoPuedeTenerASuVezPagador() {
        // hijo → madre → abuela: la madre ya tiene pagadora.
        assertThatThrownBy(() -> ReglasPagador.comprobar(hijo, false, madre, EstadoHermano.ACTIVO, abuela))
                .isInstanceOf(ExcepcionNegocio.class).hasMessageContaining("ya tiene a otro como pagador");
    }

    @Test
    void sinCiclosQuienPagaAOtrosNoPuedeTenerPagador() {
        // La madre paga al hijo; ahora se intenta que el hijo pague a la madre (ciclo de dos).
        assertThatThrownBy(() -> ReglasPagador.comprobar(madre, true, hijo, EstadoHermano.ACTIVO, madre))
                .isInstanceOf(ExcepcionNegocio.class);
        // Y que la madre, que paga a otros, tenga pagadora (cadena de tres).
        assertThatThrownBy(() -> ReglasPagador.comprobar(madre, true, abuela, EstadoHermano.ACTIVO, null))
                .isInstanceOf(ExcepcionNegocio.class).hasMessageContaining("paga las cuotas de otros");
    }
}

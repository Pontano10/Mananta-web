package es.mananta.censo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import es.mananta.censo.api.FiltroAcceso;
import es.mananta.censo.api.FiltroCenso;
import es.mananta.censo.api.FiltroEstado;
import es.mananta.censo.api.OrdenCenso;
import es.mananta.comun.error.ExcepcionNegocio;

/** Validación y valores por defecto de los filtros del censo (S19). */
class FiltroCensoTest {

    @Test
    void sinFiltrosTomaLosValoresPorDefecto() {
        FiltroCenso filtro = FiltroCenso.todos().validado();
        assertThat(filtro.buscar()).isEmpty();
        assertThat(filtro.estado()).isEqualTo(FiltroEstado.TODOS);
        assertThat(filtro.orden()).isEqualTo(OrdenCenso.NUMERO);
        assertThat(filtro.acceso()).isEqualTo(FiltroAcceso.TODOS);
        assertThat(filtro.filtraEdad()).isFalse();
    }

    @Test
    void losRangosSeComprueban() {
        assertThat(filtro(0, 120, 18, 18).validado().filtraEdad()).isTrue();
        assertCampo(filtro(-1, null, null, null), "antiguedadDesde");
        assertCampo(filtro(null, 121, null, null), "antiguedadHasta");
        assertCampo(filtro(10, 5, null, null), "antiguedadHasta");
        assertCampo(filtro(null, null, 70, 60), "edadHasta");
        assertCampo(new FiltroCenso("x".repeat(101), null, null, null, null, null, null, null, null), "buscar");
    }

    @Test
    void laAuditoriaNoGuardaElTextoBuscado() {
        FiltroCenso filtro = new FiltroCenso(" 12345678Z ", FiltroEstado.ACTIVO, null, null, 25, null, null, 80,
                FiltroAcceso.SIN_ACCESO);
        assertThat(filtro.buscar()).isEqualTo("12345678Z");
        assertThat(filtro.paraAuditoria()).containsEntry("busqueda", true).containsEntry("antiguedadDesde", "25")
                .containsEntry("edadHasta", "80").containsEntry("acceso", FiltroAcceso.SIN_ACCESO)
                .doesNotContainValue("12345678Z");
    }

    private static FiltroCenso filtro(Integer antiguedadDesde, Integer antiguedadHasta, Integer edadDesde, Integer edadHasta) {
        return new FiltroCenso(null, null, null, null, antiguedadDesde, antiguedadHasta, edadDesde, edadHasta, null);
    }

    private static void assertCampo(FiltroCenso filtro, String campo) {
        assertThatThrownBy(filtro::validado).isInstanceOfSatisfying(ExcepcionNegocio.class,
                e -> assertThat(e.campo()).isEqualTo(campo));
    }
}

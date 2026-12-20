package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import es.mananta.acceso.api.TipoPerfil;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.entidad.api.TipoEntidad;

class CatalogoPerfilesTest {

    @Test
    void laPresidenciaSeLlamaSegunElTipo() {
        assertThat(nombre(TipoEntidad.CORPORACION, "PRESIDENCIA")).isEqualTo("Presidencia");
        assertThat(nombre(TipoEntidad.COFRADIA, "PRESIDENCIA")).isEqualTo("Cofrade Mayor");
    }

    @Test
    void cincoPerfilesBaseFijosYCargosEditablesDelTipo() {
        for (TipoEntidad tipo : TipoEntidad.values()) {
            var catalogo = CatalogoPerfiles.de(tipo);
            assertThat(catalogo).filteredOn(d -> d.tipo() == TipoPerfil.BASE)
                    .extracting(CatalogoPerfiles.Definicion::codigo)
                    .containsExactly("ADMINISTRADOR", "PRESIDENCIA", "TESORERIA", "SECRETARIA", "HERMANO");
            assertThat(catalogo).filteredOn(d -> d.tipo() == TipoPerfil.CARGO).isNotEmpty()
                    .allMatch(CatalogoPerfiles.Definicion::editable);
            assertThat(catalogo).extracting(CatalogoPerfiles.Definicion::codigo).doesNotHaveDuplicates()
                    .allMatch(c -> c.matches("^[A-Z][A-Z0-9_]*$") && c.length() <= 40);
        }
        assertThat(CatalogoPerfiles.de(TipoEntidad.CORPORACION)).extracting(CatalogoPerfiles.Definicion::nombre)
                .contains("Mantenimiento del cuartel").doesNotContain("Prioste");
        assertThat(CatalogoPerfiles.de(TipoEntidad.COFRADIA)).extracting(CatalogoPerfiles.Definicion::nombre)
                .contains("Prioste").doesNotContain("Mantenimiento del cuartel");
    }

    @Test
    void elAdministradorTieneFijosConfiguracionYAccesos() {
        assertThat(CatalogoPerfiles.fijosDe("ADMINISTRADOR"))
                .containsOnlyKeys(Modulo.CONFIGURACION, Modulo.ACCESOS)
                .allSatisfy((modulo, nivel) -> assertThat(nivel).isEqualTo(NivelPermiso.EDITAR));
        assertThat(CatalogoPerfiles.fijosDe("PRESIDENCIA")).isEmpty();
        assertThat(CatalogoPerfiles.permisosFijos(List.of("HERMANO", "ADMINISTRADOR")))
                .containsExactlyInAnyOrder("CONFIGURACION:EDITAR", "ACCESOS:EDITAR");
    }

    @Test
    void matrizInicialDeLosPerfilesBase() {
        assertThat(CatalogoPerfiles.permisosIniciales("ADMINISTRADOR")).hasSize(Modulo.values().length)
                .containsValue(NivelPermiso.EDITAR).doesNotContainValue(NivelPermiso.VER);
        assertThat(CatalogoPerfiles.permisosIniciales("PRESIDENCIA")).hasSize(Modulo.values().length - 1)
                .doesNotContainKey(Modulo.ACCESOS).doesNotContainValue(NivelPermiso.EDITAR);
        assertThat(CatalogoPerfiles.permisosIniciales("TESORERIA"))
                .containsEntry(Modulo.TESORERIA, NivelPermiso.EDITAR).containsEntry(Modulo.CENSO, NivelPermiso.VER)
                .doesNotContainKey(Modulo.CONFIGURACION);
        assertThat(CatalogoPerfiles.permisosIniciales("SECRETARIA"))
                .containsEntry(Modulo.SECRETARIA, NivelPermiso.EDITAR).doesNotContainKey(Modulo.TESORERIA)
                // S37: Secretaría aprueba las reservas.
                .containsEntry(Modulo.RESERVAS, NivelPermiso.EDITAR);
        assertThat(CatalogoPerfiles.permisosIniciales("HERMANO")).isEmpty();
        assertThat(CatalogoPerfiles.permisosIniciales("PRIOSTE")).isEmpty();
    }

    private static String nombre(TipoEntidad tipo, String codigo) {
        return CatalogoPerfiles.de(tipo).stream().filter(d -> d.codigo().equals(codigo)).findFirst().orElseThrow()
                .nombre();
    }
}

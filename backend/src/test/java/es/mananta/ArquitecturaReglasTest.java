package es.mananta;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import reglas.EntidadesDeEjemplo;

/** Las reglas de multientidad de {@link ArquitecturaTest} detectan de verdad lo que prohíben. */
class ArquitecturaReglasTest {

    @Test
    void unaEntidadNuevaQueNoExtiendeEntidadScopedRompeLaBuild() {
        JavaClasses clases = new ClassFileImporter().importClasses(EntidadesDeEjemplo.SinScoped.class);

        assertThatThrownBy(() -> ArquitecturaTest.ENTIDADES_DE_NEGOCIO_EXTIENDEN_ENTIDAD_SCOPED.check(clases))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("SinScoped");
    }

    @Test
    void unaEntidadQueExtiendeEntidadScopedCumpleLaRegla() {
        JavaClasses clases = new ClassFileImporter().importClasses(EntidadesDeEjemplo.ConScoped.class);

        assertThatCode(() -> ArquitecturaTest.ENTIDADES_DE_NEGOCIO_EXTIENDEN_ENTIDAD_SCOPED.check(clases))
                .doesNotThrowAnyException();
    }
}

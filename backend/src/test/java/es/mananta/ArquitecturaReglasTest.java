package es.mananta;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;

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

    /**
     * Las pruebas no usan {@code csrf()} de spring-security-test: cambia el repositorio CSRF del filtro
     * compartido por el contexto y las clases que se ejecutan después pierden la cookie
     * {@code XSRF-TOKEN} (fallo dependiente del orden visto en la CI de S05). Se usa el token real.
     */
    @Test
    void lasPruebasNoUsanElCsrfSimuladoDeSpringSecurityTest() {
        JavaClasses pruebas = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.ONLY_INCLUDE_TESTS)
                .importPackages("es.mananta");

        ArchRuleDefinition.noClasses()
                .should().callMethod(
                        "org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors",
                        "csrf")
                .check(pruebas);
    }
}

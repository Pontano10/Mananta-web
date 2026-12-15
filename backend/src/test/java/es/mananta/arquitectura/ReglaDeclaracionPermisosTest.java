package es.mananta.arquitectura;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.EvaluationResult;

import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.ArquitecturaTestAcceso;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.comun.seguridad.SoloSesion;
import es.mananta.comun.seguridad.SoloSuperAdmin;

/** La regla «todo endpoint declara su permiso» detecta de verdad los olvidos (S14). */
class ReglaDeclaracionPermisosTest {

    @Test
    void unEndpointSinDeclaracionRompeLaRegla() {
        EvaluationResult resultado = evaluar(SinDeclaracion.class);

        assertThat(resultado.hasViolation()).isTrue();
        assertThat(resultado.getFailureReport().getDetails())
                .anySatisfy(detalle -> assertThat(detalle).contains("olvidado").contains("no declara permiso"));
    }

    @Test
    void dosDeclaracionesContradictoriasRompenLaRegla() {
        EvaluationResult resultado = evaluar(Contradictorio.class);

        assertThat(resultado.hasViolation()).isTrue();
        assertThat(resultado.getFailureReport().getDetails())
                .anySatisfy(detalle -> assertThat(detalle).contains("contradictorios"));
    }

    @Test
    void laDeclaracionDeLaClaseCubreSusMetodosYLaDelMetodoManda() {
        assertThat(evaluar(DeclaradoEnClase.class).hasViolation()).isFalse();
    }

    private static EvaluationResult evaluar(Class<?> clase) {
        JavaClasses clases = new ClassFileImporter().importClasses(clase);
        return ArquitecturaTestAcceso.endpointsDeclaranPermiso().evaluate(clases);
    }

    @RestController
    static class SinDeclaracion {
        @GetMapping("/api/olvidado")
        String olvidado() {
            return "";
        }
    }

    @RestController
    static class Contradictorio {
        @GetMapping("/api/doble")
        @SoloSesion(motivo = "prueba")
        @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
        String doble() {
            return "";
        }
    }

    @RestController
    @RequierePermiso(modulo = Modulo.CENSO, nivel = NivelPermiso.VER)
    static class DeclaradoEnClase {
        @GetMapping("/api/clase")
        String heredado() {
            return "";
        }

        @PostMapping("/api/clase")
        @SoloSuperAdmin
        String propio() {
            return "";
        }
    }
}

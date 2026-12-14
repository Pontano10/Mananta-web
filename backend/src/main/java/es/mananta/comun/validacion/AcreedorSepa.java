package es.mananta.comun.validacion;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

/** Valida con {@link Identificadores#esAcreedorSepaValido}. Un valor nulo o vacío es válido (usar {@code @NotBlank}). */
@Documented
@Constraint(validatedBy = AcreedorSepa.Validador.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface AcreedorSepa {

    String message() default "No es un identificador de acreedor SEPA válido.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validador implements ConstraintValidator<AcreedorSepa, String> {
        @Override
        public boolean isValid(String valor, ConstraintValidatorContext contexto) {
            return valor == null || valor.isBlank() || Identificadores.esAcreedorSepaValido(valor);
        }
    }
}

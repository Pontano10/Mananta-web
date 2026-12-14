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

/** Valida con {@link Identificadores#esColorAccesible}. Un valor nulo o vacío es válido (usar {@code @NotBlank}). */
@Documented
@Constraint(validatedBy = ColorAccesible.Validador.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface ColorAccesible {

    String message() default "El color debe tener el formato #RRGGBB y contraste suficiente con el texto blanco.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validador implements ConstraintValidator<ColorAccesible, String> {
        @Override
        public boolean isValid(String valor, ConstraintValidatorContext contexto) {
            return valor == null || valor.isBlank() || Identificadores.esColorAccesible(valor);
        }
    }
}

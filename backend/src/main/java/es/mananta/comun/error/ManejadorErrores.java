package es.mananta.comun.error;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import es.mananta.comun.multientidad.AccesoCruzadoException;
import jakarta.validation.ConstraintViolationException;

/**
 * Traduce las excepciones a {@link ProblemDetail} con un código estable. Nunca devuelve trazas,
 * mensajes internos ni valores enviados por el usuario.
 */
@RestControllerAdvice
public class ManejadorErrores {

    private static final Logger LOG = LoggerFactory.getLogger(ManejadorErrores.class);

    @ExceptionHandler(ExcepcionNegocio.class)
    ProblemDetail negocio(ExcepcionNegocio e) {
        return Problemas.de(e.codigo(), e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail validacion(MethodArgumentNotValidException e) {
        List<Map<String, String>> campos = e.getBindingResult().getFieldErrors().stream()
                .map(error -> Map.of(
                        "campo", error.getField(),
                        "mensaje", String.valueOf(error.getDefaultMessage())))
                .toList();
        return Problemas.deValidacion(campos);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ProblemDetail restriccion(ConstraintViolationException e) {
        List<Map<String, String>> campos = e.getConstraintViolations().stream()
                .map(violacion -> Map.of(
                        "campo", violacion.getPropertyPath().toString(),
                        "mensaje", violacion.getMessage()))
                .toList();
        return Problemas.deValidacion(campos);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ProblemDetail ilegible(Exception e) {
        return Problemas.de(CodigoError.PETICION_INVALIDA);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ProblemDetail metodo(HttpRequestMethodNotSupportedException e) {
        return Problemas.de(CodigoError.METODO_NO_PERMITIDO);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ProblemDetail noEncontrado(NoResourceFoundException e) {
        return Problemas.de(CodigoError.NO_ENCONTRADO);
    }

    /** Subida que supera el límite global de la petición (antes de llegar al servicio de ficheros). */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ProblemDetail demasiadoGrande(MaxUploadSizeExceededException e) {
        return Problemas.de(CodigoError.FICHERO_DEMASIADO_GRANDE);
    }

    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail sinPermiso(AccessDeniedException e) {
        return Problemas.de(CodigoError.SIN_PERMISO);
    }

    /** Dato de otra entidad: igual que si no existiera (ya se registró en el log de seguridad). */
    @ExceptionHandler(AccesoCruzadoException.class)
    ProblemDetail accesoCruzado(AccesoCruzadoException e) {
        return Problemas.de(CodigoError.NO_ENCONTRADO);
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail inesperado(Exception e) {
        // Al confirmar la transacción, Hibernate y Spring envuelven el error de los listeners.
        for (Throwable causa = e.getCause(); causa != null; causa = causa.getCause()) {
            if (causa instanceof AccesoCruzadoException) {
                return Problemas.de(CodigoError.NO_ENCONTRADO);
            }
        }
        LOG.error("Error no controlado", e);
        return Problemas.de(CodigoError.ERROR_INTERNO);
    }
}

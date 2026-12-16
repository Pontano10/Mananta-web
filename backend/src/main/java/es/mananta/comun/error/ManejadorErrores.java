package es.mananta.comun.error;

import java.util.HashMap;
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
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.multientidad.AccesoCruzadoException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;

/**
 * Traduce las excepciones a {@link ProblemDetail} con un código estable. Nunca devuelve trazas,
 * mensajes internos ni valores enviados por el usuario.
 */
@RestControllerAdvice
public class ManejadorErrores {

    private static final Logger LOG = LoggerFactory.getLogger(ManejadorErrores.class);

    private final Auditor auditor;

    ManejadorErrores(Auditor auditor) {
        this.auditor = auditor;
    }

    @ExceptionHandler(ExcepcionNegocio.class)
    ProblemDetail negocio(ExcepcionNegocio e) {
        if (e.campo() != null) {
            return Problemas.deValidacion(List.of(Map.of("campo", e.campo(), "mensaje", e.getMessage())));
        }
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

    /** Restricciones en parámetros de un controlador sin {@code @Validated} (validación integrada de MVC). */
    @ExceptionHandler(HandlerMethodValidationException.class)
    ProblemDetail validacionDeParametros(HandlerMethodValidationException e) {
        List<Map<String, String>> campos = e.getParameterValidationResults().stream()
                .flatMap(resultado -> resultado.getResolvableErrors().stream()
                        .map(error -> Map.of(
                                "campo", String.valueOf(resultado.getMethodParameter().getParameterName()),
                                "mensaje", String.valueOf(error.getDefaultMessage()))))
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

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestPartException.class, MultipartException.class})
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
    ProblemDetail sinPermiso(AccessDeniedException e, HttpServletRequest peticion) {
        auditarSinPermiso(auditor, peticion);
        return Problemas.de(CodigoError.SIN_PERMISO);
    }

    /** Dato de otra entidad: igual que si no existiera (ya se registró en el log de seguridad). */
    @ExceptionHandler(AccesoCruzadoException.class)
    ProblemDetail accesoCruzado(AccesoCruzadoException e) {
        auditarAccesoCruzado(e);
        return Problemas.de(CodigoError.NO_ENCONTRADO);
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail inesperado(Exception e) {
        // Al confirmar la transacción, Hibernate y Spring envuelven el error de los listeners.
        for (Throwable causa = e.getCause(); causa != null; causa = causa.getCause()) {
            if (causa instanceof AccesoCruzadoException cruzado) {
                auditarAccesoCruzado(cruzado);
                return Problemas.de(CodigoError.NO_ENCONTRADO);
            }
        }
        LOG.error("Error no controlado", e);
        return Problemas.de(CodigoError.ERROR_INTERNO);
    }

    private void auditarAccesoCruzado(AccesoCruzadoException e) {
        Map<String, Object> detalle = new HashMap<>();
        detalle.put("operacion", e.operacion());
        detalle.put("entidadDelDato", e.entidadDelDato());
        try {
            auditor.registrarDenegado("acceso.cruzado", e.recurso(), null, detalle);
        } catch (RuntimeException fallo) {
            LOG.error("No se pudo auditar un acceso cruzado", fallo);
        }
    }

    /**
     * Petición rechazada por falta de permiso (la usa también la cadena de seguridad). Se registra el
     * método y la ruta, sin parámetros.
     */
    public static void auditarSinPermiso(Auditor auditor, HttpServletRequest peticion) {
        try {
            auditor.registrarDenegado("acceso.denegado", "endpoint", null,
                    Map.of("metodo", peticion.getMethod(), "ruta", peticion.getRequestURI()));
        } catch (RuntimeException fallo) {
            LOG.error("No se pudo auditar un acceso denegado", fallo);
        }
    }
}

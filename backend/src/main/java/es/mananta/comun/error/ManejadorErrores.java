package es.mananta.comun.error;

import java.util.List;
import java.util.Locale;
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
import org.springframework.web.servlet.resource.NoResourceFoundException;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.multientidad.AccesoCruzadoException;
import es.mananta.comun.registro.FiltroIdentificadorPeticion;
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

    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail sinPermiso(AccessDeniedException e, HttpServletRequest peticion) {
        auditor.registrarDenegado(Auditor.ACCESO_DENEGADO, "peticion", null,
                Map.of("metodo", peticion.getMethod(), "ruta", recortar(peticion.getRequestURI())));
        return Problemas.de(CodigoError.SIN_PERMISO);
    }

    /** Dato de otra entidad: igual que si no existiera, pero queda en la auditoría. */
    @ExceptionHandler(AccesoCruzadoException.class)
    ProblemDetail accesoCruzado(AccesoCruzadoException e, HttpServletRequest peticion) {
        auditarAccesoCruzado(e, peticion);
        return Problemas.de(CodigoError.NO_ENCONTRADO);
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail inesperado(Exception e, HttpServletRequest peticion) {
        // Al confirmar la transacción, Hibernate y Spring envuelven el error de los listeners.
        for (Throwable causa = e.getCause(); causa != null; causa = causa.getCause()) {
            if (causa instanceof AccesoCruzadoException cruzado) {
                auditarAccesoCruzado(cruzado, peticion);
                return Problemas.de(CodigoError.NO_ENCONTRADO);
            }
        }
        LOG.error("Error no controlado", e);
        ProblemDetail problema = Problemas.de(CodigoError.ERROR_INTERNO);
        // Para que soporte encuentre el error en los logs a partir de lo que ve la persona.
        FiltroIdentificadorPeticion.actual().ifPresent(id -> problema.setProperty(Problemas.PROPIEDAD_PETICION, id));
        return problema;
    }

    private void auditarAccesoCruzado(AccesoCruzadoException e, HttpServletRequest peticion) {
        // Nombre del tipo de dato sin sufijos de proxy: «Nota$HibernateProxy…» → «nota».
        String recurso = e.recurso().split("\\$")[0].toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        auditor.registrarDenegado(Auditor.ACCESO_CRUZADO, recurso.matches("[a-z].*") ? recurso : "dato", null,
                Map.of("operacion", e.operacion(), "metodo", peticion.getMethod(),
                        "ruta", recortar(peticion.getRequestURI())));
    }

    private static String recortar(String ruta) {
        return ruta.length() <= 200 ? ruta : ruta.substring(0, 200);
    }
}

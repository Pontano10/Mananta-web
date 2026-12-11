package es.mananta.comun.error;

import java.util.List;
import java.util.Map;

import org.springframework.http.ProblemDetail;

/** Construcción uniforme de respuestas {@link ProblemDetail} (RFC 9457) con código estable. */
public final class Problemas {

    /** Propiedad con el código estable del error. */
    public static final String PROPIEDAD_ERROR = "error";

    /** Propiedad con la lista de campos inválidos en errores de validación. */
    public static final String PROPIEDAD_CAMPOS = "campos";

    /** Propiedad con el identificador de la petición en errores internos (para buscarla en los logs). */
    public static final String PROPIEDAD_PETICION = "peticion";

    private Problemas() {
    }

    public static ProblemDetail de(CodigoError codigo) {
        return de(codigo, codigo.mensaje());
    }

    public static ProblemDetail de(CodigoError codigo, String detalle) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(codigo.estado(), detalle);
        problema.setTitle(codigo.mensaje());
        problema.setProperty(PROPIEDAD_ERROR, codigo.codigo());
        return problema;
    }

    public static ProblemDetail deValidacion(List<Map<String, String>> campos) {
        ProblemDetail problema = de(CodigoError.VALIDACION);
        problema.setProperty(PROPIEDAD_CAMPOS, campos);
        return problema;
    }
}

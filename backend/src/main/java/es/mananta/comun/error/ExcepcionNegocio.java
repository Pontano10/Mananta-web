package es.mananta.comun.error;

/**
 * Error esperado de negocio que se traduce a una respuesta con su {@link CodigoError}.
 * El detalle se muestra al usuario: no debe contener datos personales ni información interna.
 */
public class ExcepcionNegocio extends RuntimeException {

    private final CodigoError codigo;

    public ExcepcionNegocio(CodigoError codigo) {
        this(codigo, codigo.mensaje());
    }

    public ExcepcionNegocio(CodigoError codigo, String detalle) {
        super(detalle);
        this.codigo = codigo;
    }

    public CodigoError codigo() {
        return codigo;
    }
}

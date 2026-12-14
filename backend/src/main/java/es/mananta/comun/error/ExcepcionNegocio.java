package es.mananta.comun.error;

/**
 * Error esperado de negocio que se traduce a una respuesta con su {@link CodigoError}.
 * El detalle se muestra al usuario: no debe contener datos personales ni información interna.
 */
public class ExcepcionNegocio extends RuntimeException {

    private final CodigoError codigo;
    private final String campo;

    public ExcepcionNegocio(CodigoError codigo) {
        this(codigo, codigo.mensaje());
    }

    public ExcepcionNegocio(CodigoError codigo, String detalle) {
        this(codigo, detalle, null);
    }

    private ExcepcionNegocio(CodigoError codigo, String detalle, String campo) {
        super(detalle);
        this.codigo = codigo;
        this.campo = campo;
    }

    /**
     * Regla de validación que solo puede comprobar el servicio (p. ej. contra datos guardados):
     * {@code 422 validacion} con el campo afectado, igual que la validación del formulario.
     */
    public static ExcepcionNegocio campoInvalido(String campo, String mensaje) {
        return new ExcepcionNegocio(CodigoError.VALIDACION, mensaje, campo);
    }

    /** Campo afectado, o {@code null}. */
    public String campo() {
        return campo;
    }

    public CodigoError codigo() {
        return codigo;
    }
}

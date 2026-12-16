package es.mananta.comun.seguridad;

/**
 * Rutas de la API que usan personas sin sesión (S26): los enlaces seguros de los envíos. Las abre
 * {@code acceso.LoginConfig} sin sesión ni CSRF; los endpoints llevan {@link SinSesion}.
 */
public final class RutasPublicas {

    public static final String ENLACE_CONSULTAR = "/api/enlaces/consultar";
    public static final String ENLACE_DESCARGAR = "/api/enlaces/descargar";

    private RutasPublicas() {
    }
}

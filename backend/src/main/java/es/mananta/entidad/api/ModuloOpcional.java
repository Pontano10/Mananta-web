package es.mananta.entidad.api;

import java.util.Arrays;
import java.util.Optional;

/**
 * Módulos que cada entidad decide si usa (S10). Los demás están siempre activos. Con el módulo
 * desactivado, toda su API ({@link #prefijoApi()}) responde {@code 404} y el menú lo oculta.
 */
public enum ModuloOpcional {
    RESERVAS("/api/reservas"),
    DONATIVOS("/api/donativos"),
    FACTURACION("/api/facturacion");

    private final String prefijoApi;

    ModuloOpcional(String prefijoApi) {
        this.prefijoApi = prefijoApi;
    }

    /** Ruta base de la API del módulo, sin barra final. */
    public String prefijoApi() {
        return prefijoApi;
    }

    /** Módulo al que pertenece una ruta de la API, si es de uno opcional. */
    public static Optional<ModuloOpcional> deRuta(String ruta) {
        return Arrays.stream(values())
                .filter(m -> ruta.equals(m.prefijoApi) || ruta.startsWith(m.prefijoApi + "/"))
                .findFirst();
    }
}

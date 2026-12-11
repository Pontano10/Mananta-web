package reglas;

import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/**
 * Entidades JPA de ejemplo para probar las reglas de arquitectura. Están fuera de {@code es.mananta}
 * para que Hibernate no las registre en las pruebas de integración.
 */
public final class EntidadesDeEjemplo {

    private EntidadesDeEjemplo() {
    }

    @Entity
    public static class SinScoped {
        @Id
        UUID id;
    }

    @Entity
    public static class ConScoped extends EntidadScoped {
        @Id
        UUID id;
    }
}

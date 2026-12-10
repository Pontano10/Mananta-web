package es.mananta.comun.multientidad;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Valores de los parámetros del filtro {@code filtroEntidad}. Hibernate los pide cada vez que ejecuta
 * una consulta, así que siempre reflejan el {@link ContextoEntidad} del momento.
 */
public final class ParametrosFiltroEntidad {

    /** Identificador que no pertenece a ninguna entidad: sin contexto no se devuelve nada. */
    static final UUID NINGUNA = new UUID(0L, 0L);

    private ParametrosFiltroEntidad() {
    }

    /** Entidad activa, o {@link #NINGUNA}. */
    public static final class EntidadActiva implements Supplier<UUID> {
        @Override
        public UUID get() {
            return ContextoEntidad.entidadActiva().orElse(NINGUNA);
        }
    }

    /** {@code true} solo en modo plataforma: entonces no se filtra. */
    public static final class Plataforma implements Supplier<Boolean> {
        @Override
        public Boolean get() {
            return ContextoEntidad.esPlataforma();
        }
    }
}

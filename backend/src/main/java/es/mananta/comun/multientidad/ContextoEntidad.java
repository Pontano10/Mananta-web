package es.mananta.comun.multientidad;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;

/**
 * Contexto de la petición o tarea en curso: usuario, entidad activa y permisos efectivos (ADR-0003).
 *
 * <p>Lo abre {@code acceso.FiltroContextoEntidad} al principio de cada petición autenticada, después
 * de comprobar en la base de datos que la persona tiene una membresía activa en la entidad activa de
 * su sesión y que la entidad no está suspendida. Nunca se construye con datos del navegador.
 *
 * <p>El filtro de Hibernate {@code filtroEntidad} lee de aquí la entidad activa: sin contexto, las
 * consultas sobre entidades {@link EntidadScoped} no devuelven nada. Las tareas sin usuario trabajan
 * entidad a entidad con {@link #ejecutarPara} o, si de verdad necesitan ver todas, con
 * {@link #ejecutarComoPlataforma}, que queda registrado.
 */
public final class ContextoEntidad {

    private static final Logger LOG_SEGURIDAD = LoggerFactory.getLogger("es.mananta.seguridad");

    private static final ThreadLocal<Datos> ACTUAL = new ThreadLocal<>();

    private ContextoEntidad() {
    }

    /**
     * Datos del contexto. {@code entidadId} es nulo si la persona no tiene entidad activa; en modo
     * plataforma las consultas no se filtran por entidad.
     */
    record Datos(UUID usuarioId, UUID entidadId, Set<String> permisos, boolean plataforma) {
    }

    /** Ámbito abierto con {@link #abrir}; al cerrarlo se restaura el contexto anterior. */
    public interface Ambito extends AutoCloseable {
        @Override
        void close();
    }

    /**
     * Abre el contexto de una petición autenticada. Solo lo llama el filtro de {@code acceso} tras
     * validar la membresía (lo comprueba una regla de arquitectura).
     *
     * @param entidadId entidad activa ya validada, o {@code null} si no hay
     */
    public static Ambito abrir(UUID usuarioId, UUID entidadId, Set<String> permisos) {
        Objects.requireNonNull(usuarioId, "usuarioId");
        return establecer(new Datos(usuarioId, entidadId, Set.copyOf(permisos), false));
    }

    /** Ejecuta una tarea sin usuario (programada, webhook…) dentro de una sola entidad. */
    public static <T> T ejecutarPara(UUID entidadId, Supplier<T> tarea) {
        Objects.requireNonNull(entidadId, "entidadId");
        Datos previo = ACTUAL.get();
        UUID usuario = previo == null ? null : previo.usuarioId();
        try (Ambito ignorado = establecer(new Datos(usuario, entidadId, Set.of(), false))) {
            return tarea.get();
        }
    }

    /**
     * Ejecuta código que ve los datos de <strong>todas</strong> las entidades (p. ej. una tarea que
     * recorre todas para generar avisos). Se registra siempre con el motivo; úsese lo mínimo.
     */
    public static <T> T ejecutarComoPlataforma(String motivo, Supplier<T> tarea) {
        if (motivo == null || motivo.isBlank()) {
            throw new IllegalArgumentException("Hay que indicar el motivo del acceso como plataforma");
        }
        Datos previo = ACTUAL.get();
        UUID usuario = previo == null ? null : previo.usuarioId();
        LOG_SEGURIDAD.warn("Acceso como plataforma a datos de todas las entidades (motivo={}, usuario={})",
                motivo, usuario);
        try (Ambito ignorado = establecer(new Datos(usuario, null, Set.of(), true))) {
            return tarea.get();
        }
    }

    /** Entidad activa, si la hay. */
    public static Optional<UUID> entidadActiva() {
        Datos datos = ACTUAL.get();
        return Optional.ofNullable(datos == null ? null : datos.entidadId());
    }

    /**
     * Entidad activa para un endpoint que trabaja con datos de una entidad. Sin entidad activa responde
     * {@code 409 sin_entidad_activa}: la persona tiene que elegir una.
     */
    public static UUID entidadActivaObligatoria() {
        return entidadActiva().orElseThrow(() -> new ExcepcionNegocio(CodigoError.SIN_ENTIDAD_ACTIVA));
    }

    /** Usuario de la petición, si la hay. */
    public static Optional<UUID> usuario() {
        Datos datos = ACTUAL.get();
        return Optional.ofNullable(datos == null ? null : datos.usuarioId());
    }

    /** Permisos efectivos en la entidad activa ({@code MODULO:NIVEL}); hasta S12, solo los fijos del Administrador. */
    public static Set<String> permisos() {
        Datos datos = ACTUAL.get();
        return datos == null ? Set.of() : datos.permisos();
    }

    /** {@code true} dentro de {@link #ejecutarComoPlataforma}. */
    public static boolean esPlataforma() {
        Datos datos = ACTUAL.get();
        return datos != null && datos.plataforma();
    }

    private static Ambito establecer(Datos datos) {
        Datos previo = ACTUAL.get();
        ACTUAL.set(datos);
        return () -> {
            if (previo == null) {
                ACTUAL.remove();
            } else {
                ACTUAL.set(previo);
            }
        };
    }
}

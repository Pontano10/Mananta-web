package es.mananta.comun.multientidad;

import java.util.UUID;

import org.hibernate.annotations.Filter;
import org.hibernate.annotations.FilterDef;
import org.hibernate.annotations.ParamDef;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.MappedSuperclass;

/**
 * Base de toda entidad JPA de negocio (ADR-0003): lleva {@code entidad_id}, que no se puede cambiar
 * una vez guardado.
 *
 * <ul>
 *   <li>El filtro {@value #FILTRO} está activo en todas las sesiones de Hibernate, también en las
 *       cargas por clave ({@code findById}): solo se ven filas de la entidad activa, y nada si no hay
 *       contexto. Las consultas SQL nativas no pasan por el filtro.</li>
 *   <li>{@link EscuchaEntidadScoped} rellena {@code entidad_id} al insertar y comprueba que coincide
 *       con la entidad activa al cargar, actualizar y borrar.</li>
 * </ul>
 *
 * Una regla de arquitectura exige que toda {@code @Entity} de negocio extienda esta clase.
 */
@MappedSuperclass
@EntityListeners(EscuchaEntidadScoped.class)
@FilterDef(
        name = EntidadScoped.FILTRO,
        autoEnabled = true,
        applyToLoadByKey = true,
        defaultCondition = "(:plataforma or entidad_id = :entidadId)",
        parameters = {
            @ParamDef(name = "entidadId", type = UUID.class, resolver = ParametrosFiltroEntidad.EntidadActiva.class),
            @ParamDef(name = "plataforma", type = Boolean.class, resolver = ParametrosFiltroEntidad.Plataforma.class)
        })
@Filter(name = EntidadScoped.FILTRO)
public abstract class EntidadScoped {

    public static final String FILTRO = "filtroEntidad";

    @Column(name = "entidad_id", nullable = false, updatable = false)
    private UUID entidadId;

    protected EntidadScoped() {
    }

    public UUID getEntidadId() {
        return entidadId;
    }

    /** Solo para {@link EscuchaEntidadScoped}: el código de negocio nunca fija la entidad. */
    void asignarEntidad(UUID entidadId) {
        this.entidadId = entidadId;
    }
}

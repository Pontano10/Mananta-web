package es.mananta.comun.multientidad;

import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreRemove;
import jakarta.persistence.PreUpdate;

/**
 * Segunda barrera del aislamiento entre entidades (ADR-0003), además del filtro de Hibernate:
 * <ul>
 *   <li>al insertar, toma {@code entidad_id} de la entidad activa; si ya venía otra, error;</li>
 *   <li>al cargar, actualizar o borrar, el dato tiene que ser de la entidad activa.</li>
 * </ul>
 * En modo plataforma se permite todo, pero al insertar hay que fijar la entidad.
 */
public class EscuchaEntidadScoped {

    private static final Logger LOG_SEGURIDAD = LoggerFactory.getLogger("es.mananta.seguridad");

    @PrePersist
    void alInsertar(EntidadScoped dato) {
        if (ContextoEntidad.esPlataforma() && dato.getEntidadId() != null) {
            return;
        }
        UUID activa = activa("insertar", dato);
        if (dato.getEntidadId() == null) {
            dato.asignarEntidad(activa);
        } else if (!activa.equals(dato.getEntidadId())) {
            throw rechazar("insertar", dato, activa);
        }
    }

    @PostLoad
    void alCargar(EntidadScoped dato) {
        comprobar("leer", dato);
    }

    @PreUpdate
    void alActualizar(EntidadScoped dato) {
        comprobar("modificar", dato);
    }

    @PreRemove
    void alBorrar(EntidadScoped dato) {
        comprobar("borrar", dato);
    }

    private static void comprobar(String operacion, EntidadScoped dato) {
        if (ContextoEntidad.esPlataforma()) {
            return;
        }
        UUID activa = activa(operacion, dato);
        if (!activa.equals(dato.getEntidadId())) {
            throw rechazar(operacion, dato, activa);
        }
    }

    private static UUID activa(String operacion, EntidadScoped dato) {
        Optional<UUID> activa = ContextoEntidad.entidadActiva();
        if (activa.isEmpty()) {
            throw rechazar(operacion, dato, null);
        }
        return activa.get();
    }

    private static AccesoCruzadoException rechazar(String operacion, EntidadScoped dato, UUID activa) {
        LOG_SEGURIDAD.warn("Acceso cruzado bloqueado: {} {} de la entidad {} con entidad activa {} (usuario={})",
                operacion, dato.getClass().getSimpleName(), dato.getEntidadId(), activa,
                ContextoEntidad.usuario().orElse(null));
        return new AccesoCruzadoException(operacion, dato.getClass().getSimpleName(), dato.getEntidadId());
    }
}

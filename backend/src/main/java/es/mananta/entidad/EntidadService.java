package es.mananta.entidad;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.entidad.api.EntidadResumen;

/** Consulta de entidades para el resto de módulos. */
@Service
public class EntidadService {

    private final EntidadRepository entidades;

    EntidadService(EntidadRepository entidades) {
        this.entidades = entidades;
    }

    @Transactional(readOnly = true)
    public Optional<EntidadResumen> buscar(UUID id) {
        return entidades.findById(id).map(Entidad::resumen);
    }

    /** Las entidades indicadas que existen, ordenadas por nombre. */
    @Transactional(readOnly = true)
    public List<EntidadResumen> buscar(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return entidades.findAllById(ids).stream()
                .map(Entidad::resumen)
                .sorted(Comparator.comparing(EntidadResumen::nombre, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }
}

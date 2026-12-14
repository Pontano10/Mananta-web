package es.mananta.entidad;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import es.mananta.entidad.api.ModuloOpcional;

/** Filas de la entidad activa (filtro común de {@code EntidadScoped}). */
interface EntidadModuloRepository extends JpaRepository<EntidadModulo, UUID> {

    Optional<EntidadModulo> findByModulo(ModuloOpcional modulo);

    List<EntidadModulo> findByActivoTrue();
}

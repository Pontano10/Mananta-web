package es.mananta.ejemplo;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Repositorio de ejemplo, solo en pruebas. */
public interface FichaRepository extends JpaRepository<Ficha, UUID> {

    /** Búsqueda exacta de un dato cifrado: por su huella, nunca por el valor. */
    List<Ficha> findByDniHuella(String huella);
}

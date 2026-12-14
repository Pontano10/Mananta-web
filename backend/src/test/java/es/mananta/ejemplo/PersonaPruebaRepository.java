package es.mananta.ejemplo;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PersonaPruebaRepository extends JpaRepository<PersonaPrueba, UUID> {

    List<PersonaPrueba> findByDniHuella(String dniHuella);
}

package es.mananta.comun.ficheros;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface FicheroRepository extends JpaRepository<Fichero, UUID> {
}

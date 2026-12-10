package es.mananta.entidad;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface EntidadRepository extends JpaRepository<Entidad, UUID> {
}

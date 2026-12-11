package es.mananta.comun.correo;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface CorreoSalienteRepository extends JpaRepository<CorreoSaliente, UUID> {
}

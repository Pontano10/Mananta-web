package es.mananta.tablon;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface AnuncioDestinatarioRepository extends JpaRepository<AnuncioDestinatario, UUID> {

    List<AnuncioDestinatario> findByAnuncioId(UUID anuncioId);

}

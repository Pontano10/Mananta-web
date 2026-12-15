package es.mananta.tablon;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface AnuncioAdjuntoRepository extends JpaRepository<AnuncioAdjunto, UUID> {

    List<AnuncioAdjunto> findByAnuncioIdOrderByOrden(UUID anuncioId);

    Optional<AnuncioAdjunto> findByAnuncioIdAndFicheroId(UUID anuncioId, UUID ficheroId);

    long countByAnuncioId(UUID anuncioId);

    /** Pares (anuncio, número de adjuntos) de los anuncios indicados. */
    @Query("select a.anuncioId, count(a) from AnuncioAdjunto a where a.anuncioId in :anuncios group by a.anuncioId")
    List<Object[]> contar(@Param("anuncios") Collection<UUID> anuncios);
}

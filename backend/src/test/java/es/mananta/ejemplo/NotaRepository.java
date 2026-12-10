package es.mananta.ejemplo;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface NotaRepository extends JpaRepository<Nota, UUID> {

    /** Consulta JPQL declarada (sin transacción propia de Spring Data): también pasa por el filtro. */
    @Query("select n from Nota n order by n.texto")
    List<Nota> todasPorTexto();

    /** SQL nativo: se salta el filtro de Hibernate, pero no la comprobación al cargar. */
    @Query(nativeQuery = true, value = "select * from nota_prueba")
    List<Nota> todasNativo();
}

package es.mananta.secretaria;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ConvocadoRepository extends JpaRepository<Convocado, UUID> {

    /** Convocados por número de hermano (sin ficha, al final) y nombre. */
    @Query("""
            select v from Convocado v where v.convocatoriaId = :convocatoria
             order by case when v.numero is null then 1 else 0 end, v.numero, v.nombre, v.id
            """)
    List<Convocado> deLaConvocatoria(@Param("convocatoria") UUID convocatoriaId);

    /** La fila de la persona en una convocatoria, por su ficha o su acceso. */
    @Query("""
            select v from Convocado v where v.convocatoriaId = :convocatoria
               and (v.hermanoId = :hermano or v.usuarioId = :usuario)
             order by v.creado
            """)
    List<Convocado> dePersona(@Param("convocatoria") UUID convocatoriaId, @Param("hermano") UUID hermano,
            @Param("usuario") UUID usuario);

    /** Convocados y presentes por convocatoria: [convocatoria, convocados, presentes]. */
    @Query("""
            select v.convocatoriaId, count(v),
                   sum(case when v.asistencia = es.mananta.secretaria.api.Asistencia.PRESENTE then 1 else 0 end)
              from Convocado v where v.convocatoriaId in :ids group by v.convocatoriaId
            """)
    List<Object[]> contar(@Param("ids") Collection<UUID> ids);

    Optional<Convocado> findByIdAndConvocatoriaId(UUID id, UUID convocatoriaId);
}

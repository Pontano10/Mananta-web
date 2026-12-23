package es.mananta.reservas;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.privacidad.DatosPersonalesHermano;
import es.mananta.comun.privacidad.Filas;

/**
 * Reservas de espacios pedidas para un hermano (S44). Se conservan (su recibo es contable); con reservas pendientes o
 * aprobadas por venir todavía no se puede suprimir.
 */
@Component
class DatosPersonalesReservas implements DatosPersonalesHermano {

    private final JdbcClient jdbc;

    DatosPersonalesReservas(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String seccion() {
        return "reservas";
    }

    @Override
    public Object exportar(UUID hermanoId) {
        return Filas.de(jdbc.sql("""
                SELECT s.nombre AS espacio, r.fecha, r.franja_nombre AS franja, r.uso, r.personas, r.importe, r.estado,
                       r.motivo, r.creado AS pedida, r.resuelta
                  FROM reserva r JOIN espacio s ON s.entidad_id = r.entidad_id AND s.id = r.espacio_id
                 WHERE r.entidad_id = :e AND r.hermano_id = :h ORDER BY r.fecha""")
                .param("e", ContextoEntidad.entidadActivaObligatoria()).param("h", hermanoId).query().listOfRows());
    }

    @Override
    public List<String> impedimentos(UUID hermanoId) {
        long vivas = jdbc.sql("""
                SELECT count(*) FROM reserva WHERE entidad_id = :e AND hermano_id = :h
                   AND (estado = 'PENDIENTE' OR (estado = 'APROBADA' AND fin > now()))""")
                .param("e", ContextoEntidad.entidadActivaObligatoria()).param("h", hermanoId)
                .query(Long.class).single();
        return vivas > 0 ? List.of("reservas_pendientes") : List.of();
    }
}

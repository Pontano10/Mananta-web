package es.mananta.tesoreria;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Correlativo de recibos por entidad y ejercicio, común a ordinarios y extraordinarios. Va dentro de la transacción. */
@Component
class NumeradorRecibos {

    private final JdbcClient jdbc;

    NumeradorRecibos(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Reserva {@code cuantos} números y devuelve el primero. */
    int reservar(UUID entidad, int ejercicio, int cuantos) {
        int ultimo = jdbc.sql("""
                INSERT INTO recibo_contador (entidad_id, ejercicio, ultimo) VALUES (:e, :j, :n)
                ON CONFLICT (entidad_id, ejercicio) DO UPDATE SET ultimo = recibo_contador.ultimo + EXCLUDED.ultimo
                RETURNING ultimo""").param("e", entidad).param("j", ejercicio).param("n", cuantos)
                .query(Integer.class).single();
        return ultimo - cuantos + 1;
    }

    /** Bloqueo por entidad: una emisión o generación de recibos a la vez. */
    void bloquear(UUID entidad) {
        jdbc.sql("SELECT count(*) FROM (SELECT pg_advisory_xact_lock(hashtextextended(:clave, 0))) x")
                .param("clave", "recibos:" + entidad).query(Long.class).single();
    }
}

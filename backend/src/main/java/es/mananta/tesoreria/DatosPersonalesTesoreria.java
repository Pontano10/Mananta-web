package es.mananta.tesoreria;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.privacidad.DatosPersonalesHermano;
import es.mananta.comun.privacidad.Filas;

/**
 * Recibos, cobros y adeudos de un hermano, como titular o como pagador (S44). Lo contable se conserva tras la
 * supresión (Código de Comercio art. 30, LGT art. 66): solo se borra su fraccionamiento propio. Con recibos por
 * cobrar o devueltos todavía no se puede suprimir.
 */
@Component
class DatosPersonalesTesoreria implements DatosPersonalesHermano {

    /** Recibos del hermano o que paga él. Parámetros {@code :e} y {@code :h}. */
    private static final String SUYOS = " r.entidad_id = :e AND (r.hermano_id = :h OR r.pagador_id = :h)";

    private final JdbcClient jdbc;

    DatosPersonalesTesoreria(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String seccion() {
        return "tesoreria";
    }

    @Override
    public Object exportar(UUID hermanoId) {
        UUID e = ContextoEntidad.entidadActivaObligatoria();
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("fraccionamientoPropio", jdbc.sql("SELECT fraccionamiento FROM cuota_fraccionamiento_hermano"
                + " WHERE entidad_id = :e AND hermano_id = :h").param("e", e).param("h", hermanoId)
                .query(String.class).optional().orElse(null));
        datos.put("recibos", Filas.de(jdbc.sql("""
                SELECT r.ejercicio, r.numero, r.tipo, r.concepto, r.importe, r.importe_cobrado, r.estado, r.fecha_inicio,
                       r.fecha_fin, r.forma_pago, CASE WHEN r.hermano_id = :h THEN 'TITULAR' ELSE 'PAGADOR' END AS papel
                  FROM recibo r WHERE""" + SUYOS + " ORDER BY r.fecha_inicio, r.numero")
                .param("e", e).param("h", hermanoId).query().listOfRows()));
        datos.put("cobros", Filas.de(jdbc.sql("""
                SELECT r.ejercicio, r.numero AS recibo, c.fecha, c.importe, c.medio, c.nota,
                       c.anulado IS NOT NULL AS anulado, c.motivo_anulacion
                  FROM cobro c JOIN recibo r ON r.entidad_id = c.entidad_id AND r.id = c.recibo_id
                 WHERE""" + SUYOS + " ORDER BY c.fecha, r.numero")
                .param("e", e).param("h", hermanoId).query().listOfRows()));
        datos.put("adeudosSepa", Filas.de(jdbc.sql("""
                SELECT m.referencia AS remesa, m.fecha_cobro, a.titular, a.iban_final, a.mandato_referencia,
                       a.secuencia, a.concepto, a.importe
                  FROM remesa_adeudo a JOIN remesa m ON m.entidad_id = a.entidad_id AND m.id = a.remesa_id
                 WHERE a.entidad_id = :e AND a.pagador_id = :h ORDER BY m.fecha_cobro""")
                .param("e", e).param("h", hermanoId).query().listOfRows()));
        return datos;
    }

    @Override
    public List<String> impedimentos(UUID hermanoId) {
        long abiertos = jdbc.sql("SELECT count(*) FROM recibo r WHERE" + SUYOS
                + " AND r.estado IN ('PENDIENTE', 'PARCIAL', 'REMESADO', 'DEVUELTO')")
                .param("e", ContextoEntidad.entidadActivaObligatoria()).param("h", hermanoId)
                .query(Long.class).single();
        return abiertos > 0 ? List.of("recibos_abiertos") : List.of();
    }

    @Override
    public Optional<LocalDate> ultimaOperacion(UUID hermanoId) {
        UUID e = ContextoEntidad.entidadActivaObligatoria();
        return jdbc.sql("""
                SELECT greatest(
                    (SELECT max(r.fecha_inicio) FROM recibo r WHERE""" + SUYOS + """
                ),
                    (SELECT max(c.fecha) FROM cobro c JOIN recibo r ON r.entidad_id = c.entidad_id AND r.id = c.recibo_id
                      WHERE""" + SUYOS + """
                ),
                    (SELECT max(m.fecha_cobro) FROM remesa_adeudo a
                       JOIN remesa m ON m.entidad_id = a.entidad_id AND m.id = a.remesa_id
                      WHERE a.entidad_id = :e AND a.pagador_id = :h))""")
                .param("e", e).param("h", hermanoId).query(LocalDate.class).optional();
    }

    @Override
    public int suprimir(UUID hermanoId) {
        return jdbc.sql("DELETE FROM cuota_fraccionamiento_hermano WHERE entidad_id = :e AND hermano_id = :h")
                .param("e", ContextoEntidad.entidadActivaObligatoria()).param("h", hermanoId).update();
    }

    @Override
    public int anonimizar(UUID hermanoId) {
        return jdbc.sql("UPDATE remesa_adeudo SET titular = :t, iban_cifrado = NULL WHERE entidad_id = :e"
                + " AND pagador_id = :h")
                .param("t", TextosTesoreria.texto("privacidad.titular_anonimo"))
                .param("e", ContextoEntidad.entidadActivaObligatoria()).param("h", hermanoId).update();
    }
}

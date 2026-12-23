package es.mananta.donativos;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.privacidad.DatosPersonalesHermano;
import es.mananta.comun.privacidad.Filas;

/**
 * Donativos de un hermano como donante (S44). El donante es un registro propio de Donativos con sus datos fiscales,
 * que se conservan por el modelo 182 y los certificados; al suprimir la ficha solo deja de estar vinculado a ella.
 */
@Component
class DatosPersonalesDonativos implements DatosPersonalesHermano {

    private final JdbcClient jdbc;

    DatosPersonalesDonativos(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String seccion() {
        return "donativos";
    }

    @Override
    public Object exportar(UUID hermanoId) {
        UUID e = ContextoEntidad.entidadActivaObligatoria();
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("donativos", Filas.de(jdbc.sql("""
                SELECT d.fecha, d.tipo, d.importe, d.medio, d.descripcion, d.estado
                  FROM donativo d JOIN donante o ON o.entidad_id = d.entidad_id AND o.id = d.donante_id
                 WHERE o.entidad_id = :e AND o.hermano_id = :h ORDER BY d.fecha""")
                .param("e", e).param("h", hermanoId).query().listOfRows()));
        return datos;
    }

    @Override
    public int suprimir(UUID hermanoId) {
        return jdbc.sql("UPDATE donante SET hermano_id = NULL WHERE entidad_id = :e AND hermano_id = :h")
                .param("e", ContextoEntidad.entidadActivaObligatoria()).param("h", hermanoId).update();
    }
}

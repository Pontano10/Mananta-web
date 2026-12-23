package es.mananta.secretaria;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.privacidad.DatosPersonalesHermano;
import es.mananta.comun.privacidad.Filas;

/**
 * Convocatorias y envíos con enlace de un hermano (S44). La asistencia se conserva: forma parte de las actas, que la
 * entidad guarda como libro oficial. Al suprimir, sus enlaces de envío se revocan y el nombre copiado en el registro
 * de envíos deja de identificarle.
 */
@Component
class DatosPersonalesSecretaria implements DatosPersonalesHermano {

    private final JdbcClient jdbc;

    DatosPersonalesSecretaria(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String seccion() {
        return "secretaria";
    }

    @Override
    public Object exportar(UUID hermanoId) {
        UUID e = ContextoEntidad.entidadActivaObligatoria();
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("convocatorias", Filas.de(jdbc.sql("""
                SELECT c.titulo, c.primera AS fecha, c.estado, v.nombre, v.confirmacion, v.asistencia
                  FROM convocatoria_convocado v
                  JOIN convocatoria c ON c.entidad_id = v.entidad_id AND c.id = v.convocatoria_id
                 WHERE v.entidad_id = :e AND v.hermano_id = :h ORDER BY c.primera""")
                .param("e", e).param("h", hermanoId).query().listOfRows()));
        datos.put("enviosRecibidos", Filas.de(jdbc.sql("""
                SELECT n.asunto, d.creado AS enviado, d.caduca_el, d.revocado_en, d.primer_acceso, d.ultimo_acceso,
                       d.consultas, d.descargas
                  FROM envio_destinatario d JOIN envio n ON n.entidad_id = d.entidad_id AND n.id = d.envio_id
                 WHERE d.entidad_id = :e AND d.hermano_id = :h ORDER BY d.creado""")
                .param("e", e).param("h", hermanoId).query().listOfRows()));
        return datos;
    }

    @Override
    public int suprimir(UUID hermanoId) {
        return jdbc.sql("""
                UPDATE envio_destinatario SET nombre = :n, revocado_en = coalesce(revocado_en, now())
                 WHERE entidad_id = :e AND hermano_id = :h""")
                .param("n", TextosActas.texto("privacidad.nombre_anonimo"))
                .param("e", ContextoEntidad.entidadActivaObligatoria()).param("h", hermanoId).update();
    }
}

package es.mananta.acceso;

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
 * Acceso a la aplicación vinculado a una ficha (S44). Al suprimir, la membresía (ya de baja) deja de apuntar a la
 * ficha y se borran las invitaciones ya cerradas, que guardan su correo. La cuenta de auth-server es de la persona y
 * no se toca.
 */
@Component
class DatosPersonalesAcceso implements DatosPersonalesHermano {

    private final JdbcClient jdbc;

    DatosPersonalesAcceso(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String seccion() {
        return "acceso";
    }

    @Override
    public Object exportar(UUID hermanoId) {
        UUID e = ContextoEntidad.entidadActivaObligatoria();
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("membresias", Filas.de(jdbc.sql("""
                SELECT m.estado, m.desde, m.hasta, u.email AS correo_de_acceso,
                       ARRAY_TO_STRING(ARRAY(SELECT p.nombre FROM membresia_perfil mp
                               JOIN perfil p ON p.id = mp.perfil_id AND p.entidad_id = mp.entidad_id
                              WHERE mp.membresia_id = m.id AND mp.entidad_id = m.entidad_id ORDER BY p.orden), ', ')
                           AS perfiles
                  FROM membresia m JOIN usuario u ON u.id = m.usuario_id
                 WHERE m.entidad_id = :e AND m.hermano_id = :h ORDER BY m.desde""")
                .param("e", e).param("h", hermanoId).query().listOfRows()));
        datos.put("invitaciones", Filas.de(jdbc.sql("""
                SELECT email AS correo, estado, creado, enviado, aceptado, caduca FROM acceso_pendiente
                 WHERE entidad_id = :e AND hermano_id = :h ORDER BY creado""")
                .param("e", e).param("h", hermanoId).query().listOfRows()));
        return datos;
    }

    @Override
    public List<String> impedimentos(UUID hermanoId) {
        UUID e = ContextoEntidad.entidadActivaObligatoria();
        long vigentes = jdbc.sql("""
                SELECT (SELECT count(*) FROM membresia WHERE entidad_id = :e AND hermano_id = :h
                          AND estado IN ('ACTIVA', 'BLOQUEADA'))
                     + (SELECT count(*) FROM acceso_pendiente WHERE entidad_id = :e AND hermano_id = :h
                          AND estado = 'PENDIENTE')""")
                .param("e", e).param("h", hermanoId).query(Long.class).single();
        return vigentes > 0 ? List.of("acceso_vigente") : List.of();
    }

    @Override
    public int suprimir(UUID hermanoId) {
        UUID e = ContextoEntidad.entidadActivaObligatoria();
        int membresias = jdbc.sql("UPDATE membresia SET hermano_id = NULL, actualizado = now()"
                + " WHERE entidad_id = :e AND hermano_id = :h AND estado = 'BAJA'")
                .param("e", e).param("h", hermanoId).update();
        int invitaciones = jdbc.sql("DELETE FROM acceso_pendiente WHERE entidad_id = :e AND hermano_id = :h"
                + " AND estado <> 'PENDIENTE'").param("e", e).param("h", hermanoId).update();
        return membresias + invitaciones;
    }
}

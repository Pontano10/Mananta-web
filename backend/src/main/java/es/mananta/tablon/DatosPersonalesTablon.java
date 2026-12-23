package es.mananta.tablon;

import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.privacidad.DatosPersonalesHermano;
import es.mananta.comun.privacidad.Filas;

/**
 * Anuncios del tablón dirigidos a un hermano en concreto (S44). La selección se conserva al suprimir: solo guarda el identificador de la ficha, y quitarla
 * cambiaría a quién va dirigido.
 */
@Component
class DatosPersonalesTablon implements DatosPersonalesHermano {

    private final JdbcClient jdbc;

    DatosPersonalesTablon(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String seccion() {
        return "tablon";
    }

    @Override
    public Object exportar(UUID hermanoId) {
        return Map.of("anunciosDirigidos", Filas.de(jdbc.sql("""
                SELECT a.titulo, a.estado, a.publicado_en FROM anuncio_destinatario d JOIN anuncio a ON a.entidad_id = d.entidad_id AND a.id = d.anuncio_id
                 WHERE d.entidad_id = :e AND d.hermano_id = :h ORDER BY a.creado""")
                .param("e", ContextoEntidad.entidadActivaObligatoria()).param("h", hermanoId).query().listOfRows()));
    }
}

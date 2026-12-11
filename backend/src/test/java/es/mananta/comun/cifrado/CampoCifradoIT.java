package es.mananta.comun.cifrado;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import es.mananta.DatosPrueba;
import es.mananta.PruebaIntegracion;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.ejemplo.Ficha;
import es.mananta.ejemplo.FichaRepository;

/** Campo cifrado con JPA contra PostgreSQL 18 real (S06): lo que queda en la base y la rotación. */
class CampoCifradoIT extends PruebaIntegracion {

    static final String DNI = "12345678Z";

    @Autowired
    FichaRepository fichas;

    @Autowired
    HuellaBusqueda huellas;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate transaccion;

    UUID entidadA;
    UUID entidadB;

    @BeforeEach
    void datos() {
        DatosPrueba datos = new DatosPrueba(jdbc);
        entidadA = datos.corporacion("A");
        entidadB = datos.cofradia("B");
    }

    @Test
    void enLaBaseNoHayTextoEnClaroYLaAplicacionLoLeeBien() {
        UUID id = guardar(entidadA, "ficha", DNI);

        String enBase = jdbc.queryForObject("SELECT dni FROM ficha_prueba WHERE id = ?", String.class, id);
        assertThat(enBase).startsWith("v2:").doesNotContain(DNI).doesNotContain("12345678");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ficha_prueba WHERE dni LIKE '%5678%'", Integer.class))
                .isZero();

        Ficha leida = ContextoEntidad.ejecutarPara(entidadA, () -> fichas.findById(id).orElseThrow());
        assertThat(leida.getDni()).isEqualTo(DNI);
    }

    @Test
    void dosValoresIgualesSeCifranDistintoYTienenLaMismaHuella() {
        UUID una = guardar(entidadA, "una", DNI);
        UUID otra = guardar(entidadA, "otra", "12.345.678-z");

        assertThat(columna("dni", una)).isNotEqualTo(columna("dni", otra));
        assertThat(columna("dni_huella", una)).isEqualTo(columna("dni_huella", otra)).hasSize(64);

        var encontradas = ContextoEntidad.ejecutarPara(entidadA,
                () -> fichas.findByDniHuella(huellas.deDocumento(DNI)));
        assertThat(encontradas).extracting(Ficha::getId).containsExactlyInAnyOrder(una, otra);
    }

    @Test
    void laBusquedaPorHuellaNoCruzaEntidades() {
        guardar(entidadA, "de A", DNI);
        UUID deB = guardar(entidadB, "de B", DNI);

        var desdeB = ContextoEntidad.ejecutarPara(entidadB, () -> fichas.findByDniHuella(huellas.deDocumento(DNI)));

        assertThat(desdeB).extracting(Ficha::getId).containsExactly(deB);
    }

    @Test
    void rotacionUnDatoConLaClaveV1SeLeeYSeReCifraConLaV2AlGuardarse() {
        UUID id = guardar(entidadA, "antigua", null);
        Cifrador soloV1 = new Cifrador(new PropiedadesCifrado("1:" + CLAVE_V1, null, null));
        jdbc.update("UPDATE ficha_prueba SET dni = ? WHERE id = ?", soloV1.cifrar(DNI), id);
        assertThat(columna("dni", id)).startsWith("v1:");

        // Se lee con la clave v1 aunque la activa sea la v2…
        assertThat(ContextoEntidad.ejecutarPara(entidadA, () -> fichas.findById(id).orElseThrow().getDni()))
                .isEqualTo(DNI);
        // …y al guardar la ficha por cualquier cambio queda cifrada con la v2.
        ContextoEntidad.ejecutarPara(entidadA, () -> transaccion.execute(estado -> {
            fichas.findById(id).orElseThrow().setAlias("renombrada");
            return null;
        }));

        assertThat(columna("dni", id)).startsWith("v2:").doesNotContain(DNI);
        assertThat(ContextoEntidad.ejecutarPara(entidadA, () -> fichas.findById(id).orElseThrow().getDni()))
                .isEqualTo(DNI);
    }

    private UUID guardar(UUID entidad, String alias, String dni) {
        return ContextoEntidad.ejecutarPara(entidad, () -> {
            Ficha ficha = new Ficha(alias);
            ficha.setDni(dni, huellas.deDocumento(dni));
            return fichas.save(ficha).getId();
        });
    }

    private String columna(String nombre, UUID id) {
        return jdbc.queryForObject("SELECT " + nombre + " FROM ficha_prueba WHERE id = ?", String.class, id);
    }
}

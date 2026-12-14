package es.mananta.comun.cifrado;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import es.mananta.DatosPrueba;
import es.mananta.PruebaIntegracion;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.ejemplo.PersonaPrueba;
import es.mananta.ejemplo.PersonaPruebaRepository;

/** Cifrado en columna contra PostgreSQL real: lo guardado no contiene el dato y la rotación funciona. */
class CifradoIT extends PruebaIntegracion {

    /** DNI inventado (letra de control correcta), nunca uno real. */
    private static final String DNI = "12345678Z";

    @Autowired
    PersonaPruebaRepository personas;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate transaccion;

    @Autowired
    Cifrador cifrador;

    @Autowired
    HuellaBusqueda huellas;

    UUID entidad;

    @BeforeEach
    void datos() {
        entidad = new DatosPrueba(jdbc).corporacion("Corporación de cifrado");
    }

    @Test
    void enLaBaseSoloQuedaElDatoCifradoConLaVersionActiva() {
        UUID id = guardar("Persona de prueba", DNI);

        String guardado = jdbc.queryForObject("SELECT dni FROM persona_prueba WHERE id = ?", String.class, id);
        assertThat(guardado).startsWith("v2:").doesNotContain(DNI).doesNotContain("12345678");
        assertThat(leer(id).getDni()).isEqualTo(DNI);
    }

    @Test
    void elMismoValorSeCifraDistintoPeroTieneLaMismaHuella() {
        UUID uno = guardar("Uno", DNI);
        UUID otro = guardar("Otro", "12.345.678-z");

        assertThat(columna(uno, "dni")).isNotEqualTo(columna(otro, "dni"));
        assertThat(columna(uno, "dni_huella")).isEqualTo(columna(otro, "dni_huella")).hasSize(64);
        assertThat(ContextoEntidad.ejecutarPara(entidad, () -> personas.findByDniHuella(huellas.dni(DNI))))
                .extracting(PersonaPrueba::getId).containsExactlyInAnyOrder(uno, otro);
    }

    @Test
    void unValorNuloSeGuardaNulo() {
        UUID id = guardar("Sin DNI", null);

        assertThat(columna(id, "dni")).isNull();
        assertThat(leer(id).getDni()).isNull();
    }

    @Test
    void unDatoConLaClaveAnteriorSeLeeYAlGuardarseSeCifraConLaActiva() {
        UUID id = guardar("Persona antigua", DNI);
        jdbc.update("UPDATE persona_prueba SET dni = ? WHERE id = ?", cifrador.cifrarCon("v1", DNI), id);
        assertThat(columna(id, "dni")).startsWith("v1:");

        ContextoEntidad.ejecutarPara(entidad, () -> transaccion.execute(estado -> {
            PersonaPrueba persona = personas.findById(id).orElseThrow();
            assertThat(persona.getDni()).isEqualTo(DNI);
            persona.setNombre("Persona renombrada");
            return null;
        }));

        assertThat(columna(id, "dni")).startsWith("v2:");
        assertThat(leer(id).getDni()).isEqualTo(DNI);
    }

    @Test
    void unDatoManipuladoEnLaBaseNoSeDescifra() {
        UUID id = guardar("Manipulada", DNI);
        String guardado = columna(id, "dni");
        // Cambiar la versión del prefijo también se detecta: va como dato autenticado.
        jdbc.update("UPDATE persona_prueba SET dni = ? WHERE id = ?", "v1" + guardado.substring(2), id);

        assertThatThrownBy(() -> leer(id)).hasStackTraceContaining("No se pudo descifrar");
    }

    private UUID guardar(String nombre, String dni) {
        String huella = dni == null ? null : huellas.dni(dni);
        return ContextoEntidad.ejecutarPara(entidad,
                () -> transaccion.execute(estado -> personas.save(new PersonaPrueba(nombre, dni, huella)).getId()));
    }

    private PersonaPrueba leer(UUID id) {
        return ContextoEntidad.ejecutarPara(entidad, () -> personas.findById(id).orElseThrow());
    }

    private String columna(UUID id, String columna) {
        return jdbc.queryForObject("SELECT " + columna + " FROM persona_prueba WHERE id = ?", String.class, id);
    }
}

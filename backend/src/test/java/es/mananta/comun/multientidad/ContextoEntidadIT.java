package es.mananta.comun.multientidad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import es.mananta.DatosPrueba;
import es.mananta.PruebaIntegracion;
import es.mananta.ejemplo.Nota;
import es.mananta.ejemplo.NotaRepository;

/** Filtro de Hibernate y verificación al escribir (S05, ADR-0003), sin pasar por la web. */
@ExtendWith(OutputCaptureExtension.class)
class ContextoEntidadIT extends PruebaIntegracion {

    @Autowired
    NotaRepository notas;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate transaccion;

    UUID entidadA;
    UUID entidadB;
    UUID notaA;
    UUID notaB;

    @BeforeEach
    void datos() {
        DatosPrueba datos = new DatosPrueba(jdbc);
        entidadA = datos.corporacion("A");
        entidadB = datos.cofradia("B");
        notaA = insertar(entidadA, "nota de A");
        notaB = insertar(entidadB, "nota de B");
    }

    @Test
    void sinContextoUnaConsultaNoDevuelveNada() {
        assertThat(ContextoEntidad.entidadActiva()).isEmpty();

        assertThat(notas.findAll()).isEmpty();
        assertThat(notas.todasPorTexto()).isEmpty();
        assertThat(notas.findById(notaA)).isEmpty();
        assertThat(notas.count()).isZero();
    }

    @Test
    void enUnaEntidadSoloSeVenSusDatosTambienPorClave() {
        ContextoEntidad.ejecutarPara(entidadA, () -> {
            assertThat(notas.findAll()).extracting(Nota::getId).containsExactly(notaA);
            assertThat(notas.todasPorTexto()).extracting(Nota::getId).containsExactly(notaA);
            assertThat(notas.findById(notaA)).isPresent();
            assertThat(notas.findById(notaB)).isEmpty();
            return null;
        });
    }

    @Test
    void comoPlataformaSeVeTodoYQuedaRegistrado(CapturedOutput salida) {
        List<UUID> ids = ContextoEntidad.ejecutarComoPlataforma("prueba de plataforma",
                () -> notas.findAll().stream().map(Nota::getId).toList());

        assertThat(ids).contains(notaA, notaB);
        assertThat(salida).contains("Acceso como plataforma").contains("motivo=prueba de plataforma");
        assertThat(ContextoEntidad.esPlataforma()).isFalse();
    }

    @Test
    void comoPlataformaHayQueIndicarElMotivo() {
        assertThatThrownBy(() -> ContextoEntidad.ejecutarComoPlataforma(" ", () -> null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void alInsertarSeTomaLaEntidadActiva() {
        UUID id = ContextoEntidad.ejecutarPara(entidadB, () -> notas.save(new Nota("nueva")).getId());

        assertThat(jdbc.queryForObject("SELECT entidad_id FROM nota_prueba WHERE id = ?", UUID.class, id))
                .isEqualTo(entidadB);
    }

    @Test
    void insertarConLaEntidadDeOtraForzadaFalla(CapturedOutput salida) {
        Nota forzada = new Nota("forzada");
        ReflectionTestUtils.setField(forzada, "entidadId", entidadB);

        assertThatThrownBy(() -> ContextoEntidad.ejecutarPara(entidadA, () -> notas.saveAndFlush(forzada)))
                .satisfies(ContextoEntidadIT::esAccesoCruzado);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM nota_prueba WHERE texto = 'forzada'", Integer.class))
                .isZero();
        assertThat(salida).contains("Acceso cruzado bloqueado: insertar Nota");
    }

    @Test
    void insertarSinContextoFalla() {
        assertThatThrownBy(() -> notas.saveAndFlush(new Nota("huérfana")))
                .satisfies(ContextoEntidadIT::esAccesoCruzado);
    }

    @Test
    void comoPlataformaSePuedeInsertarIndicandoLaEntidad() {
        Nota nota = new Nota("de plataforma");
        ReflectionTestUtils.setField(nota, "entidadId", entidadB);

        ContextoEntidad.ejecutarComoPlataforma("alta de prueba", () -> notas.saveAndFlush(nota));

        assertThat(jdbc.queryForObject("SELECT entidad_id FROM nota_prueba WHERE texto = 'de plataforma'",
                UUID.class)).isEqualTo(entidadB);
    }

    @Test
    void cambiarLaEntidadDeUnDatoAlActualizarFalla() {
        assertThatThrownBy(() -> ContextoEntidad.ejecutarPara(entidadA, () -> transaccion.execute(estado -> {
            Nota nota = notas.findById(notaA).orElseThrow();
            nota.setTexto("movida");
            ReflectionTestUtils.setField(nota, "entidadId", entidadB);
            notas.flush();
            return null;
        }))).satisfies(ContextoEntidadIT::esAccesoCruzado);
        assertThat(jdbc.queryForObject("SELECT entidad_id FROM nota_prueba WHERE id = ?", UUID.class, notaA))
                .isEqualTo(entidadA);
    }

    @Test
    void unaConsultaNativaSeSaltaElFiltroPeroNoLaComprobacionAlCargar() {
        assertThatThrownBy(() -> ContextoEntidad.ejecutarPara(entidadA, notas::todasNativo))
                .satisfies(ContextoEntidadIT::esAccesoCruzado);
    }

    @Test
    void ejecutarParaRestauraElContextoAnterior() {
        ContextoEntidad.ejecutarPara(entidadA, () -> {
            ContextoEntidad.ejecutarPara(entidadB, () -> {
                assertThat(ContextoEntidad.entidadActiva()).contains(entidadB);
                return null;
            });
            assertThat(ContextoEntidad.entidadActiva()).contains(entidadA);
            return null;
        });
        assertThat(ContextoEntidad.entidadActiva()).isEmpty();
    }

    /** El error puede llegar envuelto por Hibernate o Spring según el momento en que salte. */
    static void esAccesoCruzado(Throwable error) {
        for (Throwable causa = error; causa != null; causa = causa.getCause()) {
            if (causa instanceof AccesoCruzadoException) {
                return;
            }
        }
        throw new AssertionError("Se esperaba AccesoCruzadoException y llegó " + error, error);
    }

    private UUID insertar(UUID entidad, String texto) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO nota_prueba (id, entidad_id, texto) VALUES (?, ?, ?)", id, entidad, texto);
        return id;
    }
}

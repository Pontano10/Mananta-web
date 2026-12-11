package es.mananta.comun.auditoria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import es.mananta.DatosPrueba;
import es.mananta.PruebaIntegracion;
import es.mananta.comun.multientidad.ContextoEntidad;

/** Tabla {@code auditoria} y {@link Auditor} contra PostgreSQL 18 real (S06). */
class AuditoriaIT extends PruebaIntegracion {

    @Autowired
    Auditor auditor;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate transaccion;

    UUID entidad;
    String recursoId;

    @BeforeEach
    void datos() {
        entidad = new DatosPrueba(jdbc).corporacion("A");
        recursoId = UUID.randomUUID().toString();
    }

    @Test
    void registraQuienQueCuandoYEntidadDesdeElContexto() {
        ContextoEntidad.ejecutarPara(entidad, () -> {
            auditor.registrar("RECIBO_COBRADO", "recibo", recursoId, Map.of("importeCentimos", 2500, "manual", true));
            return null;
        });

        Map<String, Object> fila = fila();
        assertThat(fila.get("entidad_id")).isEqualTo(entidad);
        assertThat(fila).containsEntry("accion", "RECIBO_COBRADO").containsEntry("recurso", "recibo")
                .containsEntry("resultado", "EXITO");
        assertThat(fila.get("instante")).isNotNull();
        assertThat(fila.get("detalle").toString()).contains("\"importeCentimos\": 2500").contains("\"manual\": true");
    }

    @Test
    void siLaOperacionSeDeshaceSuRastroTambien() {
        assertThatThrownBy(() -> ContextoEntidad.ejecutarPara(entidad, () -> transaccion.execute(estado -> {
            auditor.registrar("RECIBO_COBRADO", "recibo", recursoId, null);
            throw new IllegalStateException("fallo de negocio");
        }))).isInstanceOf(IllegalStateException.class);

        assertThat(filas()).isZero();
    }

    @Test
    void unAccesoDenegadoQuedaAunqueLaOperacionSeDeshaga() {
        assertThatThrownBy(() -> ContextoEntidad.ejecutarPara(entidad, () -> transaccion.execute(estado -> {
            auditor.registrarDenegado("RECIBO_COBRADO", "recibo", recursoId, Map.of("motivo", "prueba"));
            throw new IllegalStateException("fallo de negocio");
        }))).isInstanceOf(IllegalStateException.class);

        assertThat(fila()).containsEntry("resultado", "DENEGADO");
    }

    @Test
    void laBaseDeDatosNoPermiteModificarNiBorrarNiVaciarLaAuditoria() {
        ContextoEntidad.ejecutarPara(entidad, () -> {
            auditor.registrar("RECIBO_COBRADO", "recibo", recursoId, null);
            return null;
        });

        assertThatThrownBy(() -> jdbc.update("UPDATE auditoria SET accion = 'OTRA' WHERE recurso_id = ?", recursoId))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("solo admite inserciones");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM auditoria WHERE recurso_id = ?", recursoId))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("solo admite inserciones");
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE auditoria"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("solo admite inserciones");
        assertThat(fila()).containsEntry("accion", "RECIBO_COBRADO");
    }

    @Test
    void elRepositorioSoloSabeInsertar() {
        Set<String> metodos = Arrays.stream(RegistroAuditoria.class.getDeclaredMethods())
                .filter(metodo -> !metodo.isSynthetic() && !Modifier.isPrivate(metodo.getModifiers()))
                .map(Method::getName)
                .collect(java.util.stream.Collectors.toSet());

        assertThat(metodos).containsExactly("insertar");
    }

    @Test
    void rechazaDetallesConDatosPersonalesOValoresNoPermitidos() {
        ContextoEntidad.ejecutarPara(entidad, () -> {
            assertThatThrownBy(() -> auditor.registrar("HERMANO_MODIFICADO", "hermano", recursoId,
                    Map.of("dniNuevo", "00000000T"))).hasMessageContaining("dato personal");
            assertThatThrownBy(() -> auditor.registrar("HERMANO_MODIFICADO", "hermano", recursoId,
                    Map.of("correoAnterior", "x"))).hasMessageContaining("dato personal");
            assertThatThrownBy(() -> auditor.registrar("HERMANO_MODIFICADO", "hermano", recursoId,
                    Map.of("objeto", new Object()))).hasMessageContaining("texto corto");
            assertThatThrownBy(() -> auditor.registrar("HERMANO_MODIFICADO", "hermano", recursoId,
                    Map.of("notas", "x".repeat(201)))).hasMessageContaining("texto corto");
            assertThatThrownBy(() -> auditor.registrar("minusculas", "hermano", recursoId, null))
                    .hasMessageContaining("acción");
            assertThatThrownBy(() -> auditor.registrar("HERMANO_MODIFICADO", "Hermano", recursoId, null))
                    .hasMessageContaining("recurso");
            assertThatThrownBy(() -> auditor.registrar("HERMANO_MODIFICADO", "hermano", "x".repeat(65), null))
                    .hasMessageContaining("identificador");
            return null;
        });

        assertThat(filas()).isZero();
    }

    @Test
    void unFalloAlRegistrarDeFormaIndependienteNoInterrumpe() {
        auditor.registrarIndependiente(new EventoAuditoria("no valida", "sesion", null, ResultadoAuditoria.ERROR,
                null, null, null));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'no valida'", Integer.class))
                .isZero();
    }

    @Test
    void registraEventosSinEntidadConUsuarioExplicito() {
        UUID usuario = UUID.randomUUID();
        auditor.registrarIndependiente(new EventoAuditoria("LOGIN", "sesion", recursoId, ResultadoAuditoria.EXITO,
                usuario, null, Map.of("origen", "prueba", "id", UUID.randomUUID(), "resultado", ResultadoAuditoria.EXITO)));

        Map<String, Object> fila = fila();
        assertThat(fila.get("usuario_id")).isEqualTo(usuario);
        assertThat(fila.get("entidad_id")).isNull();
        assertThat(fila.get("detalle").toString()).contains("\"resultado\": \"EXITO\"");
    }

    private Map<String, Object> fila() {
        return jdbc.queryForMap("SELECT * FROM auditoria WHERE recurso_id = ?", recursoId);
    }

    private int filas() {
        return jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE recurso_id = ?", Integer.class, recursoId);
    }
}

package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.CuotasCensoService;
import es.mananta.censo.api.HermanoCuota;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.EntidadService;

/**
 * Recibos de reservas (S37). Reservas no toca las tablas de Tesorería: pide aquí el recibo al aprobar y su
 * anulación al cancelar. Va siempre dentro de la transacción de quien llama.
 */
@Service
public class RecibosReservaService {

    private final JdbcClient jdbc;
    private final CuotasCensoService censo;
    private final EntidadService entidades;
    private final NumeradorRecibos numerador;
    private final CobrosService cobros;
    private final Auditor auditor;

    RecibosReservaService(JdbcClient jdbc, CuotasCensoService censo, EntidadService entidades,
            NumeradorRecibos numerador, CobrosService cobros, Auditor auditor) {
        this.jdbc = jdbc;
        this.censo = censo;
        this.entidades = entidades;
        this.numerador = numerador;
        this.cobros = cobros;
        this.auditor = auditor;
    }

    /**
     * Emite un recibo de tipo {@code RESERVA} a nombre del hermano: lo paga su pagador (o él), por domiciliación si
     * quien paga tiene mandato vigente y si no en ventanilla. Devuelve el id del recibo.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID emitir(UUID hermanoId, String concepto, BigDecimal importe, LocalDate fecha) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        UUID usuario = ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
        HermanoCuota hermano = censo.hermanoParaCuota(hermanoId)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        UUID pagador = hermano.pagadorId() == null ? hermano.id() : hermano.pagadorId();
        var inicio = entidades.inicioEjercicio();
        int ejercicio = CalendarioCuotas.ejercicioDe(fecha, inicio);
        int mes = (int) Math.min(12, ChronoUnit.MONTHS.between(
                CalendarioCuotas.inicio(ejercicio, inicio).withDayOfMonth(1), fecha.withDayOfMonth(1)) + 1);
        int numero = numerador.reservar(entidad, ejercicio, 1);
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO recibo (id, entidad_id, ejercicio, numero, tipo, hermano_id, pagador_id, plazo, plazos,
                                    mes_inicio, fecha_inicio, fecha_fin, concepto, importe, forma_pago, creado_por)
                VALUES (:id, :e, :j, :n, 'RESERVA', :h, :p, 1, 1, :m, :f, :f, :c, :i, :fp, :u)""")
                .param("id", id).param("e", entidad).param("j", ejercicio).param("n", numero).param("h", hermano.id())
                .param("p", pagador).param("m", mes).param("f", fecha).param("c", concepto).param("i", importe)
                .param("fp", hermano.pagadorConMandato() ? "DOMICILIACION" : "VENTANILLA").param("u", usuario)
                .update();
        auditor.registrar("recibo.emitir_reserva", "recibo", id, Map.of("importe", importe.toPlainString()));
        return id;
    }

    /** Anula el recibo si no tiene cobros ni está en una remesa; {@code false} si hay que revisarlo en Tesorería. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean anularSiSePuede(UUID reciboId, String motivo) {
        return cobros.anularSiSePuede(ContextoEntidad.entidadActivaObligatoria(), reciboId, motivo);
    }
}

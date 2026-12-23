package es.mananta.tesoreria;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.CuotasCensoService;
import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.HermanoCuota;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.entidad.EntidadService;
import es.mananta.tesoreria.api.AltaSinIngreso;
import es.mananta.tesoreria.api.IngresoHermano;

/**
 * Cuota de ingreso (S50): qué se propone cobrar a cada hermano y qué altas recientes están sin ella. Cobrarla es
 * emitir una cuota extraordinaria de ese hermano ({@link CuotasExtraordinariasService#cobrarIngreso}).
 */
@Service
public class CuotaIngresoService {

    /** Días desde el alta en que se avisa de que falta la cuota de ingreso. */
    static final int DIAS_ALTA_RECIENTE = 90;
    static final int MAX_ALTAS = 100;
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final CuotaService cuotas;
    private final CuotasExtraordinariasService extraordinarias;
    private final CuotasCensoService censo;
    private final EntidadService entidades;

    CuotaIngresoService(CuotaService cuotas, CuotasExtraordinariasService extraordinarias, CuotasCensoService censo,
            EntidadService entidades) {
        this.cuotas = cuotas;
        this.extraordinarias = extraordinarias;
        this.censo = censo;
        this.entidades = entidades;
    }

    /** {@code 404} si el hermano no es de la entidad activa. */
    @Transactional(readOnly = true)
    public IngresoHermano deHermano(UUID hermanoId) {
        HermanoCuota hermano = censo.hermanoParaCuota(hermanoId)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        int ejercicio = CalendarioCuotas.ejercicioDe(hermano.fechaAlta(), entidades.inicioEjercicio());
        boolean cobrable = Math.abs(ejercicio - cuotas.ejercicioActual()) <= 1;
        return new IngresoHermano(cobrable ? hermano.fechaAlta() : LocalDate.now(MADRID),
                hermano.pagadorConMandato(), hermano.estado() == EstadoHermano.BAJA,
                extraordinarias.ingresosDe(hermanoId), cuotas.cuotaIngreso());
    }

    /** Altas de los últimos 90 días sin cuota de ingreso, si la entidad la tiene activada. */
    @Transactional(readOnly = true)
    public List<AltaSinIngreso> altasSinCuota() {
        if (!cuotas.cuotaIngreso().activa()) {
            return List.of();
        }
        LocalDate desde = LocalDate.now(MADRID).minusDays(DIAS_ALTA_RECIENTE);
        Set<UUID> conCuota = extraordinarias.hermanosConIngreso();
        return censo.hermanosParaCuota().stream()
                .filter(h -> h.estado() == EstadoHermano.ACTIVO && !h.fechaAlta().isBefore(desde)
                        && !conCuota.contains(h.id()))
                .sorted(Comparator.comparing(HermanoCuota::fechaAlta).reversed().thenComparing(HermanoCuota::numero))
                .limit(MAX_ALTAS)
                .map(h -> new AltaSinIngreso(h.id(), h.numero(), h.nombreCompleto(), h.fechaAlta())).toList();
    }
}

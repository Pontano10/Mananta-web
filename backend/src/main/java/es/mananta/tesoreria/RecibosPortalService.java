package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.MembresiaService;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.tesoreria.api.DetalleRecibo;
import es.mananta.tesoreria.api.DetalleReciboPortal;
import es.mananta.tesoreria.api.PagoPortal;
import es.mananta.tesoreria.api.PaginaRecibosPortal;
import es.mananta.tesoreria.api.ReciboPortal;
import es.mananta.tesoreria.api.ReciboVista;
import es.mananta.tesoreria.api.ResumenRecibosPortal;

/**
 * «Mis recibos» del portal (S32). Un hermano ve los recibos de la entidad activa en los que su ficha es el hermano o
 * el pagador fijado en el recibo, salvo los anulados. La ficha sale siempre de la membresía de la sesión; cualquier
 * otro recibo da el mismo {@code 404} que uno inexistente.
 */
@Service
public class RecibosPortalService {

    static final int TAMANO_PAGINA = 50;

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    /** Regla de visibilidad, común a todas las consultas. Parámetros {@code :e} (entidad) y {@code :yo} (ficha). */
    static final String VISIBLES = " entidad_id = :e AND estado <> 'ANULADO' AND (hermano_id = :yo OR pagador_id = :yo)";

    /** Recibos con algo por pagar: todo lo que no está cobrado ni anulado. */
    private static final String PENDIENTES = " AND estado NOT IN ('COBRADO', 'ANULADO')";

    private final JdbcClient jdbc;
    private final MembresiaService membresias;
    private final RecibosService recibos;

    RecibosPortalService(JdbcClient jdbc, MembresiaService membresias, RecibosService recibos) {
        this.jdbc = jdbc;
        this.membresias = membresias;
        this.recibos = recibos;
    }

    /** Recibos de un ejercicio (por defecto el más reciente con recibos cuya fecha haya llegado; los plazos de años
     * futuros no lo adelantan), los más recientes primero. */
    @Transactional(readOnly = true)
    public PaginaRecibosPortal listar(Integer ejercicio, boolean soloPendientes, int pagina) {
        if (pagina < 0 || (ejercicio != null && (ejercicio < 2000 || ejercicio > 2100))) {
            throw new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
        }
        UUID yo = miFicha();
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        List<Integer> ejercicios = jdbc.sql("SELECT DISTINCT ejercicio FROM recibo WHERE" + VISIBLES
                + " ORDER BY ejercicio DESC").param("e", entidad).param("yo", yo).query(Integer.class).list();
        int elegido = ejercicio != null ? ejercicio
                : ejercicioPorDefecto(entidad, yo, ejercicios);
        String donde = VISIBLES + " AND ejercicio = :j" + (soloPendientes ? PENDIENTES : "");
        long total = jdbc.sql("SELECT count(*) FROM recibo WHERE" + donde).param("e", entidad).param("yo", yo)
                .param("j", elegido).query(Long.class).single();
        List<UUID> ids = jdbc.sql("SELECT id FROM recibo WHERE" + donde
                + " ORDER BY fecha_inicio DESC, numero DESC LIMIT :limite OFFSET :desde")
                .param("e", entidad).param("yo", yo).param("j", elegido)
                .param("limite", TAMANO_PAGINA).param("desde", (long) pagina * TAMANO_PAGINA)
                .query(UUID.class).list();
        Map<UUID, Integer> orden = new HashMap<>();
        for (int i = 0; i < ids.size(); i++) {
            orden.put(ids.get(i), i);
        }
        List<ReciboPortal> elementos = recibos.porIds(ids).stream()
                .sorted(Comparator.comparing(r -> orden.get(r.id())))
                .map(r -> vista(r, yo))
                .toList();
        return new PaginaRecibosPortal(elementos, pagina, TAMANO_PAGINA, total, elegido, ejercicios, resumen(yo));
    }

    /** Recibos con algo por pagar, de todos los ejercicios, para el inicio del portal. */
    @Transactional(readOnly = true)
    public ResumenRecibosPortal resumen() {
        return resumen(miFicha());
    }

    /** Un recibo propio o que pago, con sus pagos vigentes. */
    @Transactional(readOnly = true)
    public DetalleReciboPortal detalle(UUID id) {
        UUID yo = miFicha();
        comprobarVisible(id, yo);
        DetalleRecibo d = recibos.detalle(id);
        List<PagoPortal> pagos = d.cobros().stream()
                .filter(c -> c.anulado() == null)
                .map(c -> new PagoPortal(c.fecha(), c.importe(), c.medio()))
                .toList();
        return new DetalleReciboPortal(vista(d.recibo(), yo), pagos);
    }

    /** {@code 404 no_encontrado} si el recibo no existe, es de otra entidad, está anulado o no me toca. */
    void comprobarVisible(UUID id, UUID yo) {
        boolean visible = jdbc.sql("SELECT count(*) FROM recibo WHERE" + VISIBLES + " AND id = :id")
                .param("e", ContextoEntidad.entidadActivaObligatoria()).param("yo", yo).param("id", id)
                .query(Long.class).single() > 0;
        if (!visible) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
    }

    /** {@code 404 sin_ficha} si el acceso de la sesión no está vinculado a una ficha. */
    UUID miFicha() {
        ContextoEntidad.entidadActivaObligatoria();
        return membresias.hermanoDeLaSesion().orElseThrow(() -> new ExcepcionNegocio(CodigoError.SIN_FICHA));
    }

    private ResumenRecibosPortal resumen(UUID yo) {
        return jdbc.sql("SELECT count(*), coalesce(sum(importe - importe_cobrado), 0), "
                + "count(*) FILTER (WHERE fecha_inicio > :hoy), "
                + "coalesce(sum(importe - importe_cobrado) FILTER (WHERE fecha_inicio > :hoy), 0) FROM recibo WHERE"
                + VISIBLES + PENDIENTES).param("e", ContextoEntidad.entidadActivaObligatoria()).param("yo", yo)
                .param("hoy", LocalDate.now(MADRID))
                .query((rs, n) -> new ResumenRecibosPortal(rs.getLong(1), rs.getBigDecimal(2), rs.getLong(3),
                        rs.getBigDecimal(4))).single();
    }

    /** El último ejercicio con algún recibo ya vencido; si todos son futuros, el primero de ellos (S50). */
    private int ejercicioPorDefecto(UUID entidad, UUID yo, List<Integer> ejercicios) {
        LocalDate hoy = LocalDate.now(MADRID);
        if (ejercicios.isEmpty()) {
            return hoy.getYear();
        }
        return jdbc.sql("SELECT coalesce(max(ejercicio), :primero) FROM recibo WHERE" + VISIBLES
                + " AND fecha_inicio <= :hoy").param("e", entidad).param("yo", yo).param("hoy", hoy)
                .param("primero", ejercicios.get(ejercicios.size() - 1)).query(Integer.class).single();
    }

    private static ReciboPortal vista(ReciboVista r, UUID yo) {
        BigDecimal pendiente = r.pendiente() == null ? BigDecimal.ZERO : r.pendiente();
        return new ReciboPortal(r.id(), r.ejercicio(), r.numero(), r.hermanoId(), r.hermanoNombre(),
                yo.equals(r.hermanoId()), r.pagadorNombre(), r.concepto(), r.tipo(), r.fechaInicio(), r.fechaFin(),
                r.importe(), r.importeCobrado(), pendiente, r.formaPago(), r.estado(),
                // El motivo bancario es de la cuenta del pagador: solo lo ve él.
                yo.equals(r.pagadorId()) ? r.motivoDevolucion() : null);
    }
}

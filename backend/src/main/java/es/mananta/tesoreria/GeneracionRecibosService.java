package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.CategoriasCuotaService;
import es.mananta.censo.CuotasCensoService;
import es.mananta.censo.api.CategoriaCuotaResumen;
import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.HermanoCuota;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.InicioEjercicio;
import es.mananta.tesoreria.api.Fraccionamiento;
import es.mananta.tesoreria.api.ResumenGeneracion;

/**
 * Generación idempotente de recibos ordinarios (S27). Repetirla solo crea los plazos que faltan; dos
 * generaciones a la vez se serializan con un bloqueo por entidad.
 */
@Service
public class GeneracionRecibosService {

    private final JdbcClient jdbc;
    private final JdbcTemplate plantilla;
    private final CuotaService cuotas;
    private final CuotasCensoService censo;
    private final CategoriasCuotaService categorias;
    private final EntidadService entidades;
    private final Auditor auditor;

    GeneracionRecibosService(JdbcClient jdbc, JdbcTemplate plantilla, CuotaService cuotas, CuotasCensoService censo,
            CategoriasCuotaService categorias, EntidadService entidades, Auditor auditor) {
        this.jdbc = jdbc;
        this.plantilla = plantilla;
        this.cuotas = cuotas;
        this.censo = censo;
        this.categorias = categorias;
        this.entidades = entidades;
        this.auditor = auditor;
    }

    private record Nuevo(HermanoCuota hermano, UUID pagador, Fraccionamiento fraccionamiento,
            CalendarioCuotas.Plazo plazo, CalendarioCuotas.Importe importe) {
    }

    private record Plan(List<Nuevo> nuevos, int yaExistian, int noPagan, List<String> sinImporte) {
    }

    /** Qué se generaría, sin escribir nada. */
    // Sin readOnly: la primera consulta de categorías de una entidad crea las iniciales (S17).
    @Transactional
    public ResumenGeneracion vistaPrevia(Integer ejercicioPedido, Integer hastaMes) {
        ContextoEntidad.entidadActivaObligatoria();
        int ejercicio = cuotas.ejercicioValido(ejercicioPedido);
        int mes = mesValido(hastaMes);
        return resumen(ejercicio, mes, calcular(ejercicio, mes));
    }

    @Transactional
    public ResumenGeneracion generar(int ejercicioPedido, int hastaMes) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        UUID usuario = ContextoEntidad.usuario()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
        int ejercicio = cuotas.ejercicioValido(ejercicioPedido);
        int mes = mesValido(hastaMes);
        // Una generación a la vez por entidad: la segunda espera y ya encuentra lo creado por la primera.
        jdbc.sql("SELECT count(*) FROM (SELECT pg_advisory_xact_lock(hashtextextended(:clave, 0))) x")
                .param("clave", "recibos:" + entidad).query(Long.class).single();
        Plan plan = calcular(ejercicio, mes);
        if (!plan.sinImporte().isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.IMPORTES_INCOMPLETOS);
        }
        ResumenGeneracion resumen = resumen(ejercicio, mes, plan);
        if (plan.nuevos().isEmpty()) {
            return resumen;
        }
        InicioEjercicio inicio = entidades.inicioEjercicio();
        UUID generacion = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO recibo_generacion (id, entidad_id, ejercicio, hasta_mes, recibos, total, creado_por)
                VALUES (:id, :e, :j, :m, :n, :t, :u)""")
                .param("id", generacion).param("e", entidad).param("j", ejercicio).param("m", mes)
                .param("n", resumen.recibos()).param("t", resumen.total()).param("u", usuario).update();
        int cuantos = plan.nuevos().size();
        int ultimo = jdbc.sql("""
                INSERT INTO recibo_contador (entidad_id, ejercicio, ultimo) VALUES (:e, :j, :n)
                ON CONFLICT (entidad_id, ejercicio) DO UPDATE SET ultimo = recibo_contador.ultimo + EXCLUDED.ultimo
                RETURNING ultimo""").param("e", entidad).param("j", ejercicio).param("n", cuantos)
                .query(Integer.class).single();
        int primero = ultimo - cuantos + 1;
        List<Object[]> filas = new ArrayList<>();
        for (int i = 0; i < cuantos; i++) {
            Nuevo n = plan.nuevos().get(i);
            filas.add(new Object[] { UUID.randomUUID(), entidad, ejercicio, primero + i, generacion,
                    n.hermano().id(), n.pagador(), n.hermano().categoriaId(), n.fraccionamiento().name(),
                    n.plazo().numero(), n.plazo().total(), n.plazo().mesInicio(), Date.valueOf(n.plazo().inicio()),
                    Date.valueOf(n.plazo().fin()), CalendarioCuotas.concepto(n.plazo(), ejercicio, inicio),
                    n.importe().importe(), n.importe().prorrateado(),
                    n.hermano().pagadorConMandato() ? "DOMICILIACION" : "VENTANILLA", usuario });
        }
        plantilla.batchUpdate("""
                INSERT INTO recibo (id, entidad_id, ejercicio, numero, generacion_id, hermano_id, pagador_id,
                    categoria_cuota_id, fraccionamiento, plazo, plazos, mes_inicio, fecha_inicio, fecha_fin,
                    concepto, importe, prorrateado, forma_pago, creado_por)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", filas);
        auditor.registrar("recibos.generar", "recibo_generacion", generacion,
                Map.of("ejercicio", ejercicio, "hastaMes", mes, "recibos", resumen.recibos(),
                        "total", resumen.total().toPlainString()));
        return resumen;
    }

    /**
     * Borra los recibos de la última generación mientras todos sigan pendientes. Desde que haya cobros o
     * remesas (S29, S30) dejará de poder hacerse: {@code 409 recibos_con_movimientos}.
     */
    @Transactional
    public ResumenGeneracion deshacerUltima() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        jdbc.sql("SELECT count(*) FROM (SELECT pg_advisory_xact_lock(hashtextextended(:clave, 0))) x")
                .param("clave", "recibos:" + entidad).query(Long.class).single();
        var ultima = jdbc.sql("""
                SELECT id, ejercicio, hasta_mes, recibos, total FROM recibo_generacion
                 WHERE entidad_id = :e ORDER BY creado DESC, id DESC LIMIT 1""")
                .param("e", entidad)
                .query((rs, n) -> new Object[] { rs.getObject(1, UUID.class), rs.getInt(2), rs.getInt(3),
                        rs.getInt(4), rs.getBigDecimal(5) })
                .optional().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        UUID id = (UUID) ultima[0];
        boolean movimientos = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM recibo WHERE entidad_id = :e AND generacion_id = :g
                                AND estado <> 'PENDIENTE')""")
                .param("e", entidad).param("g", id).query(Boolean.class).single();
        if (movimientos) {
            throw new ExcepcionNegocio(CodigoError.RECIBOS_CON_MOVIMIENTOS);
        }
        jdbc.sql("DELETE FROM recibo WHERE entidad_id = :e AND generacion_id = :g").param("e", entidad)
                .param("g", id).update();
        jdbc.sql("DELETE FROM recibo_generacion WHERE entidad_id = :e AND id = :g").param("e", entidad)
                .param("g", id).update();
        auditor.registrar("recibos.deshacer", "recibo_generacion", id,
                Map.of("ejercicio", ultima[1], "hastaMes", ultima[2], "recibos", ultima[3],
                        "total", ((BigDecimal) ultima[4]).toPlainString()));
        return new ResumenGeneracion((int) ultima[1], (int) ultima[2], (int) ultima[3], (BigDecimal) ultima[4], 0, 0,
                List.of());
    }

    // --- Cálculo ---------------------------------------------------------------------------------

    private Plan calcular(int ejercicio, int hastaMes) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        InicioEjercicio inicio = entidades.inicioEjercicio();
        Fraccionamiento deLaEntidad = cuotas.fraccionamientoEntidad();
        boolean prorrateo = cuotas.prorrateoAltas();
        Map<UUID, BigDecimal> importes = cuotas.importes(ejercicio);
        Map<UUID, Fraccionamiento> propios = cuotas.fraccionamientosPropios();
        Map<UUID, String> nombres = new HashMap<>();
        for (CategoriaCuotaResumen c : categorias.listar()) {
            nombres.put(c.id(), c.nombre());
        }

        // Lo ya emitido este ejercicio: plazos por hermano y el fraccionamiento con el que se emitió.
        Map<UUID, Set<Integer>> emitidos = new HashMap<>();
        Map<UUID, Fraccionamiento> congelado = new HashMap<>();
        jdbc.sql("""
                SELECT hermano_id, mes_inicio, fraccionamiento FROM recibo
                 WHERE entidad_id = :e AND ejercicio = :j AND tipo = 'ORDINARIA'""")
                .param("e", entidad).param("j", ejercicio)
                .query((rs, n) -> {
                    UUID h = rs.getObject(1, UUID.class);
                    emitidos.computeIfAbsent(h, k -> new HashSet<>()).add(rs.getInt(2));
                    congelado.put(h, Fraccionamiento.valueOf(rs.getString(3)));
                    return 0;
                }).list();

        List<Nuevo> nuevos = new ArrayList<>();
        Set<String> sinImporte = new TreeSet<>();
        int yaExistian = 0;
        int noPagan = 0;
        for (HermanoCuota hermano : censo.hermanosParaCuota()) {
            if (hermano.estado() != EstadoHermano.ACTIVO) {
                continue;
            }
            BigDecimal anual = importes.get(hermano.categoriaId());
            if (anual == null) {
                sinImporte.add(nombres.getOrDefault(hermano.categoriaId(), "?"));
                continue;
            }
            if (anual.signum() == 0) {
                noPagan++;
                continue;
            }
            Fraccionamiento fraccionamiento = congelado.containsKey(hermano.id()) ? congelado.get(hermano.id())
                    : propios.getOrDefault(hermano.id(), deLaEntidad);
            Set<Integer> hechos = emitidos.getOrDefault(hermano.id(), Set.of());
            UUID pagador = hermano.pagadorId() == null ? hermano.id() : hermano.pagadorId();
            for (CalendarioCuotas.Plazo plazo : CalendarioCuotas.plazos(fraccionamiento, ejercicio, inicio)) {
                if (plazo.mesInicio() > hastaMes) {
                    break;
                }
                CalendarioCuotas.Importe importe = CalendarioCuotas.importe(anual, fraccionamiento, plazo,
                        hermano.fechaAlta(), prorrateo);
                if (importe == null || importe.importe().signum() <= 0) {
                    continue;
                }
                if (hechos.contains(plazo.mesInicio())) {
                    yaExistian++;
                } else {
                    nuevos.add(new Nuevo(hermano, pagador, fraccionamiento, plazo, importe));
                }
            }
        }
        nuevos.sort(Comparator.comparingInt((Nuevo n) -> n.plazo().mesInicio())
                .thenComparingInt(n -> n.hermano().numero()));
        return new Plan(nuevos, yaExistian, noPagan, List.copyOf(sinImporte));
    }

    private static ResumenGeneracion resumen(int ejercicio, int mes, Plan plan) {
        BigDecimal total = plan.nuevos().stream().map(n -> n.importe().importe()).reduce(BigDecimal.ZERO,
                BigDecimal::add);
        return new ResumenGeneracion(ejercicio, mes, plan.nuevos().size(), total, plan.yaExistian(), plan.noPagan(),
                plan.sinImporte());
    }

    private static int mesValido(Integer mes) {
        if (mes == null || mes < 1 || mes > 12) {
            throw new ExcepcionNegocio(CodigoError.PERIODO_NO_VALIDO);
        }
        return mes;
    }
}

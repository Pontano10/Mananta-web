package es.mananta.suscripcion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.suscripcion.api.ConfiguracionSuscripcion;
import es.mananta.suscripcion.api.FormularioPlan;
import es.mananta.suscripcion.api.PlanVista;
import es.mananta.suscripcion.api.TramoPlan;

/**
 * Catálogo de planes de Mananta y configuración de la suscripción (S38). Son datos de plataforma: solo los usa el
 * SuperAdmin (la autorización la pone el controlador de {@code plataforma}). Cambiar los tramos de un plan cambia la
 * cuota que se calcula desde ese momento; lo ya cobrado (S39) no se toca.
 */
@Service
public class PlanesService {

    static final int MAX_TRAMOS = 20;
    static final int DIAS_PRUEBA_DEFECTO = 30;

    private static final String RECURSO = "plan";

    private final JdbcClient jdbc;
    private final Auditor auditor;

    PlanesService(JdbcClient jdbc, Auditor auditor) {
        this.jdbc = jdbc;
        this.auditor = auditor;
    }

    @Transactional(readOnly = true)
    public List<PlanVista> listar() {
        Map<UUID, List<TramoPlan>> tramos = todosLosTramos();
        UUID porDefecto = configuracion().planPorDefectoId();
        return jdbc.sql("""
                SELECT p.id, p.nombre, p.descripcion,
                       (SELECT count(*) FROM suscripcion_entidad s WHERE s.plan_id = p.id) AS entidades
                  FROM plan p ORDER BY lower(p.nombre), p.id""")
                .query((rs, n) -> {
                    UUID id = rs.getObject(1, UUID.class);
                    return new PlanVista(id, rs.getString(2), rs.getString(3), tramos.getOrDefault(id, List.of()),
                            rs.getInt(4), id.equals(porDefecto));
                })
                .list();
    }

    @Transactional(readOnly = true)
    public PlanVista ver(UUID id) {
        return listar().stream().filter(p -> p.id().equals(id)).findFirst()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    /** Tramos de un plan, en orden; vacío si no existe. */
    @Transactional(readOnly = true)
    public List<TramoPlan> tramos(UUID planId) {
        return jdbc.sql("SELECT hasta_hermanos, importe FROM plan_tramo WHERE plan_id = :p ORDER BY orden")
                .param("p", planId)
                .query((rs, n) -> new TramoPlan((Integer) rs.getObject(1), rs.getBigDecimal(2))).list();
    }

    /** Nombre del plan, si existe. */
    @Transactional(readOnly = true)
    public Optional<String> nombre(UUID planId) {
        return jdbc.sql("SELECT nombre FROM plan WHERE id = :p").param("p", planId).query(String.class).optional();
    }

    @Transactional
    public PlanVista crear(FormularioPlan formulario) {
        List<TramoPlan> tramos = validarTramos(formulario.tramos());
        UUID id = UUID.randomUUID();
        String nombre = formulario.nombre().strip();
        try {
            jdbc.sql("INSERT INTO plan (id, nombre, descripcion) VALUES (:id, :n, :d)")
                    .param("id", id).param("n", nombre).param("d", textoONulo(formulario.descripcion())).update();
        } catch (DuplicateKeyException e) {
            throw nombreRepetido();
        }
        guardarTramos(id, tramos);
        auditor.registrar("plan.crear", RECURSO, id, Map.of("nombre", nombre, "tramos", describir(tramos)));
        return ver(id);
    }

    @Transactional
    public PlanVista modificar(UUID id, FormularioPlan formulario) {
        List<TramoPlan> antes = bloquear(id);
        List<TramoPlan> tramos = validarTramos(formulario.tramos());
        String nombre = formulario.nombre().strip();
        try {
            jdbc.sql("UPDATE plan SET nombre = :n, descripcion = :d, actualizado = now() WHERE id = :id")
                    .param("id", id).param("n", nombre).param("d", textoONulo(formulario.descripcion())).update();
        } catch (DuplicateKeyException e) {
            throw nombreRepetido();
        }
        jdbc.sql("DELETE FROM plan_tramo WHERE plan_id = :id").param("id", id).update();
        guardarTramos(id, tramos);
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("nombre", nombre);
        detalle.put("tramosAntes", describir(antes));
        detalle.put("tramos", describir(tramos));
        auditor.registrar("plan.modificar", RECURSO, id, detalle);
        return ver(id);
    }

    /** Borra un plan que ninguna entidad tiene y que no es el de por defecto; si no, {@code 409 en_uso}. */
    @Transactional
    public void borrar(UUID id) {
        bloquear(id);
        long usos = jdbc.sql("SELECT count(*) FROM suscripcion_entidad WHERE plan_id = :id").param("id", id)
                .query(Long.class).single();
        UUID porDefecto = configuracion().planPorDefectoId();
        if (usos > 0 || id.equals(porDefecto)) {
            throw new ExcepcionNegocio(CodigoError.EN_USO, usos > 0
                    ? "Hay entidades con este plan: cámbiales el plan antes de borrarlo."
                    : "Es el plan por defecto de las altas nuevas: elige otro antes de borrarlo.");
        }
        String nombre = nombre(id).orElse("");
        jdbc.sql("DELETE FROM plan WHERE id = :id").param("id", id).update();
        auditor.registrar("plan.borrar", RECURSO, id, Map.of("nombre", nombre));
    }

    // --- Configuración ---------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public ConfiguracionSuscripcion configuracion() {
        return jdbc.sql("SELECT dias_prueba, plan_defecto_id FROM suscripcion_configuracion WHERE id = 1")
                .query((rs, n) -> new ConfiguracionSuscripcion(rs.getInt(1), rs.getObject(2, UUID.class)))
                .optional().orElse(new ConfiguracionSuscripcion(DIAS_PRUEBA_DEFECTO, null));
    }

    @Transactional
    public ConfiguracionSuscripcion configurar(ConfiguracionSuscripcion nueva) {
        if (nueva.planPorDefectoId() != null && nombre(nueva.planPorDefectoId()).isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("planPorDefectoId", "El plan no existe.");
        }
        ConfiguracionSuscripcion antes = configuracion();
        jdbc.sql("""
                INSERT INTO suscripcion_configuracion (id, dias_prueba, plan_defecto_id) VALUES (1, :d, :p)
                ON CONFLICT (id) DO UPDATE SET dias_prueba = :d, plan_defecto_id = :p, actualizado = now()""")
                .param("d", nueva.diasPrueba()).param("p", nueva.planPorDefectoId()).update();
        Map<String, Object> detalle = new HashMap<>();
        detalle.put("diasPruebaAntes", antes.diasPrueba());
        detalle.put("diasPrueba", nueva.diasPrueba());
        detalle.put("planPorDefectoAntes", String.valueOf(antes.planPorDefectoId()));
        detalle.put("planPorDefecto", String.valueOf(nueva.planPorDefectoId()));
        auditor.registrar("suscripcion.configurar", "suscripcion_configuracion", 1, detalle);
        return configuracion();
    }

    // --- Tramos ----------------------------------------------------------------------------------------------

    /**
     * Comprueba que los tramos tienen límites estrictamente crecientes y que solo el último, y siempre él, no tiene
     * límite (así todo número de hermanos tiene precio). Devuelve los importes con dos decimales.
     */
    static List<TramoPlan> validarTramos(List<TramoPlan> tramos) {
        if (tramos == null || tramos.isEmpty() || tramos.size() > MAX_TRAMOS) {
            throw ExcepcionNegocio.campoInvalido("tramos", "Un plan tiene de 1 a " + MAX_TRAMOS + " tramos.");
        }
        List<TramoPlan> limpios = new ArrayList<>();
        Integer anterior = null;
        for (int i = 0; i < tramos.size(); i++) {
            TramoPlan tramo = tramos.get(i);
            boolean ultimo = i == tramos.size() - 1;
            String campo = "tramos[" + i + "]";
            if (tramo == null || tramo.importe() == null || tramo.importe().signum() < 0) {
                throw ExcepcionNegocio.campoInvalido(campo + ".importe", "Indica un importe de 0 o más.");
            }
            if (ultimo && tramo.hastaHermanos() != null) {
                throw ExcepcionNegocio.campoInvalido(campo + ".hastaHermanos",
                        "El último tramo no tiene límite de hermanos.");
            }
            if (!ultimo) {
                if (tramo.hastaHermanos() == null || tramo.hastaHermanos() < 1) {
                    throw ExcepcionNegocio.campoInvalido(campo + ".hastaHermanos",
                            "Indica hasta cuántos hermanos llega este tramo.");
                }
                if (anterior != null && tramo.hastaHermanos() <= anterior) {
                    throw ExcepcionNegocio.campoInvalido(campo + ".hastaHermanos",
                            "Cada tramo debe llegar a más hermanos que el anterior.");
                }
                anterior = tramo.hastaHermanos();
            }
            BigDecimal importe = tramo.importe();
            if (importe.scale() > 2 || importe.compareTo(new BigDecimal("99999.99")) > 0) {
                throw ExcepcionNegocio.campoInvalido(campo + ".importe", "El importe no es válido.");
            }
            limpios.add(new TramoPlan(tramo.hastaHermanos(), importe.setScale(2, RoundingMode.UNNECESSARY)));
        }
        return limpios;
    }

    /**
     * Número de orden (desde 1) del tramo que corresponde a {@code hermanos} activos: el primero cuyo límite los
     * alcanza, o el último (sin límite).
     */
    static int tramoPara(List<TramoPlan> tramos, long hermanos) {
        for (int i = 0; i < tramos.size(); i++) {
            Integer hasta = tramos.get(i).hastaHermanos();
            if (hasta == null || hermanos <= hasta) {
                return i + 1;
            }
        }
        return tramos.size();
    }

    private void guardarTramos(UUID plan, List<TramoPlan> tramos) {
        for (int i = 0; i < tramos.size(); i++) {
            jdbc.sql("INSERT INTO plan_tramo (plan_id, orden, hasta_hermanos, importe) VALUES (:p, :o, :h, :i)")
                    .param("p", plan).param("o", i + 1).param("h", tramos.get(i).hastaHermanos())
                    .param("i", tramos.get(i).importe()).update();
        }
    }

    private Map<UUID, List<TramoPlan>> todosLosTramos() {
        Map<UUID, List<TramoPlan>> porPlan = new HashMap<>();
        jdbc.sql("SELECT plan_id, hasta_hermanos, importe FROM plan_tramo ORDER BY plan_id, orden")
                .query(rs -> {
                    porPlan.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>())
                            .add(new TramoPlan((Integer) rs.getObject(2), rs.getBigDecimal(3)));
                });
        return porPlan;
    }

    /** Bloquea el plan para cambiarlo y devuelve sus tramos; {@code 404} si no existe. */
    private List<TramoPlan> bloquear(UUID id) {
        jdbc.sql("SELECT id FROM plan WHERE id = :id FOR UPDATE").param("id", id).query(UUID.class).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        return tramos(id);
    }

    /** «≤10: 15.00 · ≤50: 25.00 · resto: 40.00», para la auditoría. */
    static String describir(List<TramoPlan> tramos) {
        List<String> partes = new ArrayList<>();
        for (TramoPlan t : tramos) {
            partes.add((t.hastaHermanos() == null ? "resto" : "≤" + t.hastaHermanos()) + ": " + t.importe().toPlainString());
        }
        return String.join(" · ", partes);
    }

    private static ExcepcionNegocio nombreRepetido() {
        return new ExcepcionNegocio(CodigoError.NOMBRE_REPETIDO, "Ya hay otro plan con ese nombre.");
    }

    private static String textoONulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }
}

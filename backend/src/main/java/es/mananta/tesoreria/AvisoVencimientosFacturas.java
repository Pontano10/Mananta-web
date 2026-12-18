package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import es.mananta.acceso.MembresiaService;
import es.mananta.acceso.api.PersonaConPerfil;
import es.mananta.comun.correo.CorreoNuevo;
import es.mananta.comun.correo.ServicioCorreo;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.entidad.EntidadService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Aviso diario de vencimientos de facturas recibidas (S34). Por entidad, un solo correo resumen a cada persona con
 * Tesorería EDITAR, solo si hay algo que avisar. Cada factura pendiente se avisa una vez al entrar en el plazo (N días,
 * configurable; 0 apaga el correo) y otra al vencer sin pagar. Las marcas se guardan en la misma transacción que
 * encola los correos, así que relanzar la tarea no repite avisos.
 */
@Component
class AvisoVencimientosFacturas {

    static final String BLOQUEO = "aviso-vencimientos-facturas";
    private static final Logger LOG = LoggerFactory.getLogger(AvisoVencimientosFacturas.class);

    private final JdbcClient jdbc;
    private final MembresiaService membresias;
    private final EntidadService entidades;
    private final ServicioCorreo correo;
    private final TransactionTemplate transaccion;
    private final String urlPublica;

    AvisoVencimientosFacturas(JdbcClient jdbc, MembresiaService membresias, EntidadService entidades,
            ServicioCorreo correo, PlatformTransactionManager transacciones,
            @Value("${mananta.url-publica:}") String urlPublica) {
        this.jdbc = jdbc;
        this.membresias = membresias;
        this.entidades = entidades;
        this.correo = correo;
        this.transaccion = new TransactionTemplate(transacciones);
        this.urlPublica = urlPublica == null ? "" : urlPublica.strip().replaceAll("/+$", "");
    }

    @Scheduled(cron = "${mananta.facturas.aviso-cron:0 0 8 * * *}", zone = "Europe/Madrid")
    @SchedulerLock(name = BLOQUEO, lockAtMostFor = "PT30M")
    public void avisarTodas() {
        LocalDate hoy = EjerciciosContablesService.hoy();
        for (UUID entidad : entidadesConAvisos(hoy)) {
            try {
                boolean activa = entidades.buscar(entidad).map(e -> e.estado().permiteEntrar()).orElse(false);
                if (activa) {
                    // La entidad se fija antes de abrir la transacción para que valga el filtro común.
                    ContextoEntidad.ejecutarPara(entidad, () -> transaccion.execute(estado -> avisar(entidad, hoy)));
                }
            } catch (RuntimeException e) {
                LOG.warn("No se pudo preparar el aviso de vencimientos de una entidad (entidad={})", entidad, e);
            }
        }
    }

    /** Entidades con alguna factura pendiente que avisar hoy. Recorre todas: solo lee identificadores. */
    List<UUID> entidadesConAvisos(LocalDate hoy) {
        return jdbc.sql("""
                SELECT DISTINCT f.entidad_id FROM factura_recibida f
                  LEFT JOIN cuota_configuracion c ON c.entidad_id = f.entidad_id
                 WHERE f.estado = 'PENDIENTE' AND COALESCE(c.aviso_facturas_dias, :defecto) > 0
                   AND ((f.aviso_vencida IS NULL AND f.fecha_vencimiento < :hoy)
                     OR (f.aviso_plazo IS NULL AND f.fecha_vencimiento >= :hoy
                         AND f.fecha_vencimiento <= :hoy + COALESCE(c.aviso_facturas_dias, :defecto)))""")
                .param("hoy", hoy).param("defecto", FacturasRecibidasService.AVISO_POR_DEFECTO)
                .query(UUID.class).list();
    }

    private record Aviso(UUID id, String proveedor, String numero, LocalDate vencimiento, BigDecimal importe,
            boolean vencida) {
    }

    /** Avisa de las facturas de la entidad activa y devuelve cuántos correos ha encolado. */
    int avisar(UUID entidad, LocalDate hoy) {
        int dias = jdbc.sql("SELECT aviso_facturas_dias FROM cuota_configuracion WHERE entidad_id = :e")
                .param("e", entidad).query(Integer.class).optional().orElse(FacturasRecibidasService.AVISO_POR_DEFECTO);
        if (dias == 0) {
            return 0;
        }
        List<Aviso> avisos = jdbc.sql("""
                SELECT f.id, p.nombre, f.numero, f.fecha_vencimiento, f.importe, f.fecha_vencimiento < :hoy
                  FROM factura_recibida f JOIN proveedor p ON p.entidad_id = f.entidad_id AND p.id = f.proveedor_id
                 WHERE f.entidad_id = :e AND f.estado = 'PENDIENTE'
                   AND ((f.aviso_vencida IS NULL AND f.fecha_vencimiento < :hoy)
                     OR (f.aviso_plazo IS NULL AND f.fecha_vencimiento BETWEEN :hoy AND :limite))
                 ORDER BY f.fecha_vencimiento, p.nombre, f.numero
                 FOR UPDATE OF f""")
                .param("e", entidad).param("hoy", hoy).param("limite", hoy.plusDays(dias))
                .query((rs, n) -> new Aviso(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getObject(4, LocalDate.class), rs.getBigDecimal(5), rs.getBoolean(6)))
                .list();
        if (avisos.isEmpty()) {
            return 0;
        }
        List<Map<String, Object>> vencidas = new ArrayList<>();
        List<Map<String, Object>> proximas = new ArrayList<>();
        for (Aviso a : avisos) {
            Map<String, Object> linea = new HashMap<>();
            linea.put("proveedor", a.proveedor());
            linea.put("numero", a.numero());
            linea.put("vencimiento", TextosTesoreria.fecha(a.vencimiento()));
            linea.put("importe", TextosTesoreria.importe(a.importe()) + " €");
            (a.vencida() ? vencidas : proximas).add(linea);
        }
        Map<String, String> destinatarios = new LinkedHashMap<>();
        for (PersonaConPerfil persona : membresias.personasConPermiso(Modulo.TESORERIA, NivelPermiso.EDITAR)) {
            if (persona.email() != null) {
                String email = persona.email().strip().toLowerCase(Locale.ROOT);
                if (ServicioCorreo.direccionValida(email)) {
                    destinatarios.putIfAbsent(email, persona.nombre());
                }
            }
        }
        String asunto = correo.texto("facturas.asunto", avisos.size());
        String enlace = urlPublica.isEmpty() ? "" : urlPublica + "/gestion/tesoreria/facturas?plazo=ambas";
        destinatarios.forEach((email, nombre) -> {
            Map<String, Object> variables = new HashMap<>();
            variables.put("nombrePersona", nombre == null ? "" : nombre);
            variables.put("vencidas", vencidas);
            variables.put("proximas", proximas);
            variables.put("dias", dias);
            variables.put("enlace", enlace);
            correo.encolar(new CorreoNuevo(email, asunto, "facturas-vencimiento", variables));
        });
        // Se marcan aunque nadie tenga Tesorería EDITAR: el aviso de hoy ya no es útil mañana.
        List<UUID> ids = avisos.stream().map(Aviso::id).toList();
        jdbc.sql("""
                UPDATE factura_recibida SET aviso_plazo = COALESCE(aviso_plazo, now()),
                       aviso_vencida = CASE WHEN fecha_vencimiento < :hoy THEN COALESCE(aviso_vencida, now())
                                            ELSE aviso_vencida END
                 WHERE entidad_id = :e AND id IN (:ids)""")
                .param("hoy", hoy).param("e", entidad).param("ids", ids).update();
        return destinatarios.size();
    }
}

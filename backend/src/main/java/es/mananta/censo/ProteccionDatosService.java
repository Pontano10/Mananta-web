package es.mananta.censo;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.FichaHermano;
import es.mananta.censo.api.SupresionPrevia;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.cifrado.Cifrador;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.privacidad.DatosPersonalesHermano;
import es.mananta.comun.privacidad.Filas;
import es.mananta.comun.seguridad.InterceptorPermisos;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import tools.jackson.databind.json.JsonMapper;

/**
 * Derechos de protección de datos de un hermano (S44; RGPD arts. 15, 17 y 20, LOPDGDD art. 32).
 *
 * <ul>
 *   <li><b>Exportación:</b> todos sus datos, de todos los módulos, en un JSON en claro. No se guarda en el
 *       servidor; queda en la auditoría (sin valores) y se limita a 10 por hora y persona.</li>
 *   <li><b>Supresión:</b> solo de una ficha de baja y sin nada pendiente. Borra en el momento lo que no hay que
 *       conservar y deja bloqueado lo que obliga la ley (número, nombre, periodos y lo contable) hasta el
 *       31 de diciembre del año de la última operación más {@code mananta.privacidad.anios-conservacion} años.</li>
 *   <li><b>Anonimización:</b> al acabar ese plazo (o en el momento, si no hay nada que conservar).</li>
 * </ul>
 * Cada módulo aporta su parte con {@link DatosPersonalesHermano}; el censo los recorre sin depender de ellos.
 */
@Service
public class ProteccionDatosService {

    static final String RECURSO = "hermano";
    static final String ACCION_EXPORTAR = "hermano.exportar_datos";
    static final int MAXIMO_EXPORTACIONES_HORA = 10;
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final HermanoRepository hermanos;
    private final HermanoService servicioHermanos;
    private final FichaDeLaSesion fichaDeLaSesion;
    private final List<DatosPersonalesHermano> modulos;
    private final JdbcClient jdbc;
    private final Cifrador cifrador;
    private final Auditor auditor;
    private final JsonMapper json;
    private final int aniosConservacion;

    ProteccionDatosService(HermanoRepository hermanos, HermanoService servicioHermanos, FichaDeLaSesion fichaDeLaSesion,
            List<DatosPersonalesHermano> modulos, JdbcClient jdbc, Cifrador cifrador, Auditor auditor, JsonMapper json,
            @Value("${mananta.privacidad.anios-conservacion:6}") int aniosConservacion) {
        if (aniosConservacion < 1 || aniosConservacion > 30) {
            throw new IllegalStateException("mananta.privacidad.anios-conservacion debe estar entre 1 y 30");
        }
        this.hermanos = hermanos;
        this.servicioHermanos = servicioHermanos;
        this.fichaDeLaSesion = fichaDeLaSesion;
        this.modulos = modulos.stream().sorted(Comparator.comparing(DatosPersonalesHermano::seccion)).toList();
        this.jdbc = jdbc;
        this.cifrador = cifrador;
        this.auditor = auditor;
        this.json = json;
        this.aniosConservacion = aniosConservacion;
    }

    /** Fichero exportado y su nombre. */
    public record Exportacion(byte[] contenido, String nombre) {

        @Override
        public String toString() {
            return "Exportacion[" + nombre + "]";
        }
    }

    // --- Exportación (arts. 15 y 20) ----------------------------------------------------------------

    /** Exportación desde Gestión. {@code 404} si no existe, {@code 409 datos_suprimidos}, {@code 429}. */
    @Transactional
    public Exportacion exportar(UUID id) {
        Hermano hermano = obligatorio(id);
        hermano.exigirNoSuprimido();
        return exportar(hermano, "gestion",
                "datos-hermano-" + hermano.getNumero() + "-" + LocalDate.now(MADRID) + ".json");
    }

    /** Exportación de los datos propios desde el portal: la ficha sale de la sesión. */
    @Transactional
    public Exportacion exportarPropios() {
        Hermano hermano = fichaDeLaSesion.obligatoria();
        if (hermano.isSuprimido()) {
            throw new ExcepcionNegocio(CodigoError.SIN_FICHA);
        }
        return exportar(hermano, "portal", "mis-datos-" + LocalDate.now(MADRID) + ".json");
    }

    private Exportacion exportar(Hermano hermano, String origen, String nombre) {
        if (auditor.contarRecientes(ACCION_EXPORTAR, Duration.ofHours(1)) >= MAXIMO_EXPORTACIONES_HORA) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        Map<String, Object> raiz = new LinkedHashMap<>();
        raiz.put("formato", "mananta-datos-hermano/1");
        raiz.put("generado", java.time.Instant.now().toString());
        raiz.put("ficha", ficha(hermano));
        raiz.put("censo", censo(hermano.getId()));
        Map<String, Object> secciones = new LinkedHashMap<>();
        for (DatosPersonalesHermano modulo : modulos) {
            secciones.put(modulo.seccion(), modulo.exportar(hermano.getId()));
        }
        raiz.put("modulos", secciones);
        byte[] contenido = json.writerWithDefaultPrettyPrinter().writeValueAsBytes(raiz);
        auditor.registrar(ACCION_EXPORTAR, RECURSO, hermano.getId(), Map.of("origen", origen));
        return new Exportacion(contenido, nombre);
    }

    private static Map<String, Object> ficha(Hermano h) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("numero", h.getNumero());
        f.put("nombre", h.getNombre());
        f.put("apellido1", h.getApellido1());
        f.put("apellido2", h.getApellido2());
        f.put("dni", h.getDni());
        f.put("fechaNacimiento", texto(h.getFechaNacimiento()));
        f.put("sexo", h.getSexo() == null ? null : h.getSexo().name());
        f.put("estado", h.getEstado().name());
        f.put("fechaAlta", texto(h.getFechaAlta()));
        f.put("fechaBaja", texto(h.getFechaBaja()));
        f.put("email", h.getEmail());
        f.put("telefono", h.getTelefono());
        f.put("direccion", h.getDireccion());
        f.put("codigoPostal", h.getCodigoPostal());
        f.put("localidad", h.getLocalidad());
        f.put("provincia", h.getProvincia());
        f.put("iban", h.getIban());
        f.put("observaciones", h.getObservaciones());
        return f;
    }

    private Map<String, Object> censo(UUID id) {
        UUID e = ContextoEntidad.entidadActivaObligatoria();
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("periodos", Filas.de(jdbc.sql("""
                SELECT fecha_alta, fecha_baja, motivo_baja, observacion_baja FROM hermano_periodo
                 WHERE entidad_id = :e AND hermano_id = :h ORDER BY fecha_alta""")
                .param("e", e).param("h", id).query().listOfRows()));
        datos.put("categoriaCuota", jdbc.sql("""
                SELECT c.nombre FROM hermano h JOIN categoria_cuota c ON c.id = h.categoria_cuota_id
                 WHERE h.entidad_id = :e AND h.id = :h""")
                .param("e", e).param("h", id).query(String.class).optional().orElse(null));
        datos.put("pagador", jdbc.sql("""
                SELECT p.numero || ' · ' || p.nombre || ' ' || p.apellido1 FROM hermano h JOIN hermano p
                    ON p.entidad_id = h.entidad_id AND p.id = h.pagador_id WHERE h.entidad_id = :e AND h.id = :h""")
                .param("e", e).param("h", id).query(String.class).optional().orElse(null));
        datos.put("dependientes", jdbc.sql("""
                SELECT numero || ' · ' || nombre || ' ' || apellido1 FROM hermano
                 WHERE entidad_id = :e AND pagador_id = :h ORDER BY numero""")
                .param("e", e).param("h", id).query(String.class).list());
        datos.put("mandatosSepa", Filas.de(jdbc.sql("""
                SELECT referencia, fecha_firma, tipo, estado, fecha_ultimo_cobro, fecha_cancelacion, motivo_cancelacion
                  FROM mandato_sepa WHERE entidad_id = :e AND hermano_id = :h ORDER BY fecha_firma""")
                .param("e", e).param("h", id).query().listOfRows()));
        datos.put("solicitudesCambio", jdbc.sql("""
                SELECT campos, email, telefono, direccion, codigo_postal, localidad, provincia, comentario, estado,
                       motivo_rechazo, creada_en, resuelta_en
                  FROM solicitud_cambio_datos WHERE entidad_id = :e AND hermano_id = :h ORDER BY creada_en""")
                .param("e", e).param("h", id)
                .query((rs, n) -> {
                    Map<String, Object> s = new LinkedHashMap<>();
                    s.put("campos", rs.getString("campos"));
                    s.put("email", rs.getString("email"));
                    s.put("telefono", descifrar(rs.getString("telefono")));
                    s.put("direccion", descifrar(rs.getString("direccion")));
                    s.put("codigoPostal", descifrar(rs.getString("codigo_postal")));
                    s.put("localidad", rs.getString("localidad"));
                    s.put("provincia", rs.getString("provincia"));
                    s.put("comentario", rs.getString("comentario"));
                    s.put("estado", rs.getString("estado"));
                    s.put("motivoRechazo", rs.getString("motivo_rechazo"));
                    s.put("creada", rs.getTimestamp("creada_en").toInstant().toString());
                    var resuelta = rs.getTimestamp("resuelta_en");
                    s.put("resuelta", resuelta == null ? null : resuelta.toInstant().toString());
                    return s;
                }).list());
        return datos;
    }

    private String descifrar(String guardado) {
        return guardado == null ? null : cifrador.descifrar(guardado);
    }

    // --- Supresión (art. 17; LOPDGDD art. 32) -------------------------------------------------------

    /** Lo que impide suprimir y hasta cuándo se conservaría lo bloqueado si se suprime hoy. */
    @Transactional(readOnly = true)
    public SupresionPrevia comprobar(UUID id) {
        exigirConfiguracion("hermano.suprimir_datos", id);
        Hermano hermano = obligatorio(id);
        if (hermano.isSuprimido()) {
            return new SupresionPrevia(false, List.of("datos_suprimidos"), hermano.getConservarHasta());
        }
        List<String> impedimentos = impedimentos(hermano);
        return new SupresionPrevia(impedimentos.isEmpty(), impedimentos, conservarHasta(id));
    }

    /**
     * Suprime los datos de una ficha de baja. {@code numero} debe ser el de la ficha (confirmación). {@code 409
     * supresion_impedida} con los motivos en el detalle, {@code 409 datos_suprimidos} si ya se hizo.
     */
    @Transactional
    public FichaHermano suprimir(UUID id, Integer numero) {
        exigirConfiguracion("hermano.suprimir_datos", id);
        Hermano hermano = hermanos.bloquear(List.of(id)).stream().findFirst()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        hermano.exigirNoSuprimido();
        if (numero == null || hermano.getNumero() != numero) {
            throw ExcepcionNegocio.campoInvalido("numero", "Escribe el número de este hermano para confirmar.");
        }
        List<String> impedimentos = impedimentos(hermano);
        if (!impedimentos.isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.SUPRESION_IMPEDIDA, String.join(",", impedimentos));
        }
        LocalDate hasta = conservarHasta(id);
        UUID e = ContextoEntidad.entidadActivaObligatoria();
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("solicitudes", jdbc.sql("DELETE FROM solicitud_cambio_datos WHERE entidad_id = :e AND hermano_id = :h")
                .param("e", e).param("h", id).update());
        jdbc.sql("UPDATE hermano_periodo SET observacion_baja = NULL WHERE entidad_id = :e AND hermano_id = :h")
                .param("e", e).param("h", id).update();
        jdbc.sql("UPDATE mandato_sepa SET observacion = NULL WHERE entidad_id = :e AND hermano_id = :h")
                .param("e", e).param("h", id).update();
        for (DatosPersonalesHermano modulo : modulos) {
            detalle.put(modulo.seccion(), modulo.suprimir(id));
        }
        hermano.suprimir(hasta, ContextoEntidad.usuario().orElse(null));
        hermanos.saveAndFlush(hermano);
        detalle.put("conservarHasta", hasta.toString());
        auditor.registrar("hermano.suprimir_datos", RECURSO, id, detalle);
        if (!hasta.isAfter(LocalDate.now(MADRID))) {
            anonimizar(id);
        }
        return servicioHermanos.fichaTrasCambio(id);
    }

    private List<String> impedimentos(Hermano hermano) {
        List<String> motivos = new ArrayList<>();
        if (hermano.getEstado() != EstadoHermano.BAJA) {
            motivos.add("no_esta_de_baja");
        }
        for (DatosPersonalesHermano modulo : modulos) {
            for (String m : modulo.impedimentos(hermano.getId())) {
                if (!motivos.contains(m)) {
                    motivos.add(m);
                }
            }
        }
        return motivos;
    }

    /** 31 de diciembre del año de la última operación más el plazo; hoy si no hay nada que conservar. */
    LocalDate conservarHasta(UUID id) {
        Optional<LocalDate> ultima = modulos.stream().map(m -> m.ultimaOperacion(id)).flatMap(Optional::stream)
                .max(Comparator.naturalOrder());
        return ultima.map(f -> LocalDate.of(f.getYear() + aniosConservacion, 12, 31)).orElse(LocalDate.now(MADRID));
    }

    /** Sin CONFIGURACION:EDITAR (de inicio, solo el Administrador), 403. */
    private void exigirConfiguracion(String accion, UUID id) {
        if (!InterceptorPermisos.cumple(ContextoEntidad.permisos(), Modulo.CONFIGURACION, NivelPermiso.EDITAR)) {
            auditor.registrarDenegado(accion, RECURSO, id, Map.of("falta", NivelPermiso.EDITAR.de(Modulo.CONFIGURACION)));
            throw new AccessDeniedException("Sin permiso " + NivelPermiso.EDITAR.de(Modulo.CONFIGURACION));
        }
    }

    // --- Anonimización ------------------------------------------------------------------------------

    /**
     * Quita lo que aún identifica a una ficha suprimida: el nombre pasa a «Hermano suprimido» y cada módulo
     * anonimiza lo suyo. Idempotente: una ficha ya anonimizada o no suprimida no cambia.
     */
    @Transactional
    public boolean anonimizar(UUID id) {
        Hermano hermano = hermanos.bloquear(List.of(id)).stream().findFirst().orElse(null);
        if (hermano == null || !hermano.isSuprimido() || hermano.getAnonimizadoEl() != null) {
            return false;
        }
        Map<String, Object> detalle = new LinkedHashMap<>();
        for (DatosPersonalesHermano modulo : modulos) {
            detalle.put(modulo.seccion(), modulo.anonimizar(id));
        }
        hermano.anonimizar(TextosCenso.texto("supresion.nombre"), TextosCenso.texto("supresion.apellido"));
        hermanos.saveAndFlush(hermano);
        auditor.registrar("hermano.anonimizar", RECURSO, id, detalle);
        return true;
    }

    /** Fichas suprimidas cuyo plazo acabó antes de {@code hoy}, de todas las entidades: (entidad, ficha). */
    List<UUID[]> vencidas(LocalDate hoy) {
        return jdbc.sql("""
                SELECT entidad_id, id FROM hermano
                 WHERE suprimido_el IS NOT NULL AND anonimizado_el IS NULL AND conservar_hasta < :hoy
                 ORDER BY conservar_hasta LIMIT 500""")
                .param("hoy", hoy)
                .query((rs, n) -> new UUID[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)}).list();
    }

    private Hermano obligatorio(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return hermanos.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static String texto(LocalDate fecha) {
        return fecha == null ? null : fecha.toString();
    }
}

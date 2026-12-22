package es.mananta.suscripcion;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.cifrado.Cifrador;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.sepa.CaracteresSepa;
import es.mananta.comun.validacion.Identificadores;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.EntidadDetalle;
import es.mananta.suscripcion.api.AcreedorMananta;
import es.mananta.suscripcion.api.DatosAcreedor;
import es.mananta.suscripcion.api.DatosMandatoEntidad;
import es.mananta.suscripcion.api.EstadoMandatoEntidad;
import es.mananta.suscripcion.api.MandatoEntidad;
import es.mananta.suscripcion.api.MandatosEntidad;

/**
 * Datos de Mananta como acreedor SEPA y mandatos de las entidades (S39). Los IBAN se guardan cifrados (ADR-0006) y
 * nunca salen en claro por la API ni en la auditoría: solo se descifran para escribir el fichero de la remesa.
 */
@Service
public class MandatosEntidadService {

    /** Meses sin cobros tras los que caduca un mandato (SDD Core Rulebook), como los de los hermanos (S17). */
    static final int MESES_CADUCIDAD = 36;
    private static final String RECURSO = "suscripcion_mandato";

    private final JdbcClient jdbc;
    private final Cifrador cifrador;
    private final EntidadService entidades;
    private final Auditor auditor;

    MandatosEntidadService(JdbcClient jdbc, Cifrador cifrador, EntidadService entidades, Auditor auditor) {
        this.jdbc = jdbc;
        this.cifrador = cifrador;
        this.entidades = entidades;
        this.auditor = auditor;
    }

    // --- Acreedor ----------------------------------------------------------------------------------------

    /** Datos de Mananta como acreedor, con el IBAN enmascarado. */
    public AcreedorMananta acreedor() {
        return jdbc.sql("""
                SELECT acreedor_nombre, acreedor_iban_final, acreedor_id, acreedor_iban_cifrado IS NOT NULL
                  FROM suscripcion_configuracion WHERE id = 1""")
                .query((rs, n) -> {
                    String nombre = rs.getString(1);
                    String id = rs.getString(3);
                    boolean completo = nombre != null && id != null && rs.getBoolean(4);
                    return new AcreedorMananta(nombre, rs.getString(2), id, completo);
                }).single();
    }

    /** Guarda los datos del acreedor. Sin IBAN nuevo se queda el guardado (y hace falta que haya uno). */
    @Transactional
    public AcreedorMananta guardarAcreedor(DatosAcreedor datos) {
        String nombre = datos.nombre().strip();
        String identificador = Identificadores.normalizar(datos.identificador());
        if (!Identificadores.esAcreedorSepaValido(identificador)) {
            throw ExcepcionNegocio.campoInvalido("identificador",
                    "El identificador de acreedor SEPA no es válido (ES, dos dígitos de control, sufijo y NIF).");
        }
        String iban = Identificadores.normalizar(datos.iban());
        boolean cambiaIban = iban != null;
        if (cambiaIban && !Identificadores.esIbanValido(iban)) {
            throw ExcepcionNegocio.campoInvalido("iban", "El IBAN no es válido.");
        }
        if (!cambiaIban && ibanGuardado().isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("iban", "Indica la cuenta en la que Mananta recibe los cobros.");
        }
        if (cambiaIban) {
            jdbc.sql("""
                    UPDATE suscripcion_configuracion SET acreedor_iban_cifrado = :i, acreedor_iban_final = :f,
                           actualizado = now() WHERE id = 1""")
                    .param("i", cifrador.cifrar(iban)).param("f", finalIban(iban)).update();
        }
        jdbc.sql("""
                UPDATE suscripcion_configuracion SET acreedor_nombre = :n, acreedor_id = :id, actualizado = now()
                 WHERE id = 1""").param("n", nombre).param("id", identificador).update();
        auditor.registrar("suscripcion.acreedor", "suscripcion_configuracion", 1,
                Map.of("nombre", nombre, "identificador", identificador, "ibanCambiado", cambiaIban));
        return acreedor();
    }

    /** Acreedor con el IBAN en claro, solo para escribir el fichero; vacío si faltan datos. */
    Optional<Acreedor> acreedorParaRemesa() {
        AcreedorMananta a = acreedor();
        if (!a.completo() || !CaracteresSepa.esIdentificador(a.identificador())) {
            return Optional.empty();
        }
        return ibanGuardado().map(iban -> new Acreedor(a.nombre(), iban, a.identificador()));
    }

    record Acreedor(String nombre, String iban, String identificador) {
        @Override
        public String toString() {
            return "Acreedor";
        }
    }

    private Optional<String> ibanGuardado() {
        return jdbc.sql("SELECT acreedor_iban_cifrado FROM suscripcion_configuracion WHERE id = 1")
                .query((rs, n) -> rs.getString(1)).optional().flatMap(Optional::ofNullable).map(cifrador::descifrar);
    }

    // --- Mandatos -------------------------------------------------------------------------------------------

    /** Mandatos de una entidad (el vigente y el historial) y valores propuestos para uno nuevo; {@code 404}. */
    public MandatosEntidad listar(UUID entidadId) {
        EntidadDetalle entidad = entidad(entidadId);
        List<MandatoEntidad> todos = jdbc.sql(SELECT + " WHERE entidad_id = :e ORDER BY creado DESC")
                .param("e", entidadId).query(this::mandato).list();
        MandatoEntidad vigente = todos.stream().filter(m -> m.estado() == EstadoMandatoEntidad.VIGENTE).findFirst()
                .orElse(null);
        return new MandatosEntidad(vigente, todos, referenciaSugerida(entidad, todos.size()),
                CaracteresSepa.texto(entidad.datos().nombre(), 70));
    }

    /** Registra el mandato vigente de una entidad. */
    @Transactional
    public MandatoEntidad crear(UUID entidadId, DatosMandatoEntidad datos) {
        entidad(entidadId);
        String referencia = datos.referencia().strip().toUpperCase(Locale.ROOT);
        if (!CaracteresSepa.esIdentificador(referencia)) {
            throw ExcepcionNegocio.campoInvalido("referencia",
                    "La referencia solo admite letras sin tilde, números y - / ? : ( ) . , ' +, sin espacios.");
        }
        LocalDate hoy = SuscripcionService.hoy();
        if (datos.fechaFirma().isAfter(hoy) || datos.fechaFirma().isBefore(LocalDate.of(2009, 11, 1))) {
            throw ExcepcionNegocio.campoInvalido("fechaFirma", "La fecha de firma no puede ser futura.");
        }
        String iban = Identificadores.normalizar(datos.iban());
        if (vigente(entidadId).isPresent()) {
            throw new ExcepcionNegocio(CodigoError.MANDATO_VIGENTE_EXISTE);
        }
        Integer usada = jdbc.sql("SELECT count(*) FROM suscripcion_mandato WHERE referencia = :r")
                .param("r", referencia).query(Integer.class).single();
        if (usada > 0) {
            throw new ExcepcionNegocio(CodigoError.REFERENCIA_DUPLICADA);
        }
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("""
                    INSERT INTO suscripcion_mandato (id, entidad_id, referencia, titular, iban_cifrado, iban_final,
                                                     fecha_firma, creado_por)
                    VALUES (:id, :e, :r, :t, :i, :f, :ff, :u)""")
                    .param("id", id).param("e", entidadId).param("r", referencia).param("t", datos.titular().strip())
                    .param("i", cifrador.cifrar(iban)).param("f", finalIban(iban)).param("ff", datos.fechaFirma())
                    .param("u", ContextoEntidad.usuario().orElse(null)).update();
        } catch (DuplicateKeyException e) {
            throw new ExcepcionNegocio(CodigoError.MANDATO_VIGENTE_EXISTE);
        }
        auditar(entidadId, "suscripcion.mandato_crear", id,
                Map.of("referencia", referencia, "fechaFirma", datos.fechaFirma().toString()));
        return porId(entidadId, id);
    }

    /** Cancela el mandato vigente indicado ({@code 409 conflicto} si ya no lo está). */
    @Transactional
    public MandatoEntidad cancelar(UUID entidadId, UUID mandatoId, String motivo) {
        entidad(entidadId);
        porId(entidadId, mandatoId);
        int cambiados = jdbc.sql("""
                UPDATE suscripcion_mandato SET estado = 'CANCELADO', cancelado = now(), motivo_cancelacion = :m
                 WHERE id = :id AND entidad_id = :e AND estado = 'VIGENTE'""")
                .param("m", motivo.strip()).param("id", mandatoId).param("e", entidadId).update();
        if (cambiados == 0) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO, "Este mandato ya no está vigente.");
        }
        auditar(entidadId, "suscripcion.mandato_cancelar", mandatoId, Map.of("motivo", motivo.strip()));
        return porId(entidadId, mandatoId);
    }

    /** Mandato vigente de una entidad, para la remesa (con el IBAN en claro) o para mostrarlo. */
    Optional<MandatoParaCobro> vigente(UUID entidadId) {
        return jdbc.sql("""
                SELECT id, referencia, titular, iban_cifrado, fecha_firma, fecha_ultimo_cobro FROM suscripcion_mandato
                 WHERE entidad_id = :e AND estado = 'VIGENTE'""")
                .param("e", entidadId)
                .query((rs, n) -> new MandatoParaCobro(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getObject(5, LocalDate.class), rs.getObject(6, LocalDate.class)))
                .optional();
    }

    /** Mandatos vigentes de todas las entidades, de una vez (para planificar la remesa); el IBAN sigue cifrado. */
    Map<UUID, MandatoParaCobro> vigentes() {
        Map<UUID, MandatoParaCobro> mapa = new HashMap<>();
        jdbc.sql("""
                SELECT entidad_id, id, referencia, titular, iban_cifrado, fecha_firma, fecha_ultimo_cobro
                  FROM suscripcion_mandato WHERE estado = 'VIGENTE'""")
                .query((rs, n) -> mapa.put(rs.getObject(1, UUID.class), new MandatoParaCobro(rs.getObject(2, UUID.class),
                        rs.getString(3), rs.getString(4), rs.getString(5), rs.getObject(6, LocalDate.class),
                        rs.getObject(7, LocalDate.class)))).list();
        return mapa;
    }

    /** El IBAN del mandato en claro (solo para el fichero). */
    String iban(MandatoParaCobro mandato) {
        return cifrador.descifrar(mandato.ibanCifrado());
    }

    /** Mandato vigente de una entidad con lo necesario para cobrar; el IBAN sigue cifrado. */
    record MandatoParaCobro(UUID id, String referencia, String titular, String ibanCifrado, LocalDate fechaFirma,
            LocalDate fechaUltimoCobro) {

        boolean caducado(LocalDate fecha) {
            LocalDate desde = fechaUltimoCobro != null ? fechaUltimoCobro : fechaFirma;
            return desde.plusMonths(MESES_CADUCIDAD).isBefore(fecha);
        }

        String ibanFinal(String iban) {
            return finalIban(iban);
        }

        @Override
        public String toString() {
            return "Mandato[" + referencia + "]";
        }
    }

    /** El mandato que ve la propia entidad: el vigente o, si no hay, el último. */
    Optional<MandatoEntidad> ultimo(UUID entidadId) {
        return jdbc.sql(SELECT + " WHERE entidad_id = :e ORDER BY (estado = 'VIGENTE') DESC, creado DESC LIMIT 1")
                .param("e", entidadId).query(this::mandato).optional();
    }

    // --- Auxiliares -------------------------------------------------------------------------------------------

    private static final String SELECT = """
            SELECT id, referencia, titular, iban_final, fecha_firma, estado, fecha_ultimo_cobro, motivo_cancelacion,
                   creado FROM suscripcion_mandato""";

    private MandatoEntidad mandato(ResultSet rs, int n) throws SQLException {
        LocalDate firma = rs.getObject("fecha_firma", LocalDate.class);
        LocalDate ultimo = rs.getObject("fecha_ultimo_cobro", LocalDate.class);
        EstadoMandatoEntidad estado = EstadoMandatoEntidad.valueOf(rs.getString("estado"));
        boolean caducado = estado == EstadoMandatoEntidad.VIGENTE
                && (ultimo != null ? ultimo : firma).plusMonths(MESES_CADUCIDAD).isBefore(SuscripcionService.hoy());
        return new MandatoEntidad(rs.getObject("id", UUID.class), rs.getString("referencia"), rs.getString("titular"),
                rs.getString("iban_final"), firma, estado, ultimo, caducado, rs.getString("motivo_cancelacion"),
                rs.getTimestamp("creado").toInstant());
    }

    private MandatoEntidad porId(UUID entidadId, UUID id) {
        return jdbc.sql(SELECT + " WHERE entidad_id = :e AND id = :id").param("e", entidadId).param("id", id)
                .query(this::mandato).optional().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private EntidadDetalle entidad(UUID entidadId) {
        return entidades.detalle(entidadId).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    /** {@code MNT-<SLUG>-01}: el slug en mayúsculas (cabe en 35 con el número). */
    private String referenciaSugerida(EntidadDetalle entidad, int anteriores) {
        String base = CaracteresSepa.texto(entidad.slug() == null ? "" : entidad.slug(), 200)
                .toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "-").replaceAll("(^-+|-+$)", "");
        if (base.isEmpty()) {
            base = entidad.id().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        }
        base = "MNT-" + (base.length() > 24 ? base.substring(0, 24).replaceAll("-+$", "") : base);
        int n = anteriores + 1;
        String referencia;
        do {
            referencia = String.format(Locale.ROOT, "%s-%02d", base, n++);
        } while (jdbc.sql("SELECT count(*) FROM suscripcion_mandato WHERE referencia = :r").param("r", referencia)
                .query(Integer.class).single() > 0);
        return referencia;
    }

    private void auditar(UUID entidadId, String accion, UUID mandatoId, Map<String, ?> detalle) {
        Map<String, Object> d = new LinkedHashMap<>(detalle);
        d.put("mandato", mandatoId.toString());
        ContextoEntidad.ejecutarPara(entidadId, () -> {
            auditor.registrar(accion, RECURSO, entidadId, d);
            return null;
        });
    }

    static String finalIban(String iban) {
        String limpio = iban.replace(" ", "");
        return limpio.substring(Math.max(0, limpio.length() - 4));
    }
}

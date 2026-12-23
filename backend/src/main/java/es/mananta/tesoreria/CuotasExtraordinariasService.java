package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.CategoriasCuotaService;
import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.CuotasCensoService;
import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.HermanoCuota;
import es.mananta.censo.api.HermanoReferencia;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.InicioEjercicio;
import es.mananta.secretaria.AsistenciaCobroService;
import es.mananta.secretaria.api.PaginaConvocatoriasCelebradas;
import es.mananta.secretaria.api.PresentesConvocatoria;
import es.mananta.tesoreria.api.AlcanceCuotaExtra;
import es.mananta.tesoreria.api.AsistenciaCuotaExtra;
import es.mananta.tesoreria.api.ConvocatoriaCobrable;
import es.mananta.tesoreria.api.DatosCobroIngreso;
import es.mananta.tesoreria.api.DatosCuotaExtra;
import es.mananta.tesoreria.api.EstadoCuotaExtra;
import es.mananta.tesoreria.api.FormaPago;
import es.mananta.tesoreria.api.Fraccionamiento;
import es.mananta.tesoreria.api.HermanoCuotaExtra;
import es.mananta.tesoreria.api.PaginaConvocatoriasCobrables;
import es.mananta.tesoreria.api.PaginaCuotasExtra;
import es.mananta.tesoreria.api.ResumenCuotaExtra;
import es.mananta.tesoreria.api.ResumenEmision;
import es.mananta.tesoreria.api.VistaCuotaExtra;

/**
 * Cuotas extraordinarias (S28): se preparan como borrador, se emiten (un recibo por hermano y plazo, en la
 * misma tabla y numeración que los ordinarios) y después se puede añadir o quitar hermanos o retirar la
 * emisión mientras los recibos sigan pendientes. Emitir es idempotente: nunca duplica. Con alcance
 * {@code ASISTENTES} (S49), los hermanos salen de los presentes de una convocatoria celebrada.
 */
@Service
public class CuotasExtraordinariasService {

    static final int TAMANO_PAGINA = 25;

    private final JdbcClient jdbc;
    private final JdbcTemplate plantilla;
    private final CuotaService cuotas;
    private final CuotasCensoService censo;
    private final ContactosCensoService referencias;
    private final CategoriasCuotaService categorias;
    private final EntidadService entidades;
    private final NumeradorRecibos numerador;
    private final Auditor auditor;
    private final AsistenciaCobroService asistencia;

    CuotasExtraordinariasService(JdbcClient jdbc, JdbcTemplate plantilla, CuotaService cuotas,
            CuotasCensoService censo, ContactosCensoService referencias, CategoriasCuotaService categorias,
            EntidadService entidades, NumeradorRecibos numerador, Auditor auditor, AsistenciaCobroService asistencia) {
        this.jdbc = jdbc;
        this.plantilla = plantilla;
        this.cuotas = cuotas;
        this.censo = censo;
        this.referencias = referencias;
        this.categorias = categorias;
        this.entidades = entidades;
        this.numerador = numerador;
        this.auditor = auditor;
        this.asistencia = asistencia;
    }

    private record Cuota(UUID id, String concepto, String descripcion, BigDecimal importe, LocalDate fechaCargo,
            int plazos, AlcanceCuotaExtra alcance, EstadoCuotaExtra estado, long version,
            Fraccionamiento frecuencia, boolean ingreso, FormaPago formaPago, UUID convocatoriaId) {

        LocalDate fechaPlazo(int plazo) {
            return fechaCargo.plusMonths((plazo - 1L) * frecuencia.mesesPlazo());
        }
    }

    // --- Consulta -------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public PaginaCuotasExtra listar(int pagina, boolean ingreso) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (pagina < 0) {
            throw new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
        }
        long total = jdbc.sql("SELECT count(*) FROM cuota_extraordinaria WHERE entidad_id = :e AND ingreso = :i")
                .param("e", entidad).param("i", ingreso).query(Long.class).single();
        List<ResumenCuotaExtra> filas = jdbc.sql(SELECT_RESUMEN
                + " WHERE c.entidad_id = :e AND c.ingreso = :i ORDER BY c.fecha_cargo DESC, c.id LIMIT :l OFFSET :d")
                .param("e", entidad).param("i", ingreso).param("l", TAMANO_PAGINA).param("d", (long) pagina * TAMANO_PAGINA)
                .query(CuotasExtraordinariasService::resumen).list();
        return new PaginaCuotasExtra(conNombres(filas), pagina, TAMANO_PAGINA, total);
    }

    @Transactional(readOnly = true)
    public VistaCuotaExtra ver(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return vista(entidad, cargar(entidad, id));
    }

    /** Qué se emitiría ahora: hermanos, recibos y total, sin escribir nada. */
    @Transactional(readOnly = true)
    public ResumenEmision vistaPrevia(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Cuota cuota = cargar(entidad, id);
        List<HermanoCuota> destinatarios = destinatarios(entidad, cuota);
        Set<String> hechos = recibosExistentes(entidad, id);
        int nuevos = 0;
        BigDecimal total = BigDecimal.ZERO;
        for (HermanoCuota h : destinatarios) {
            for (int n = 1; n <= cuota.plazos(); n++) {
                if (!hechos.contains(h.id() + ":" + n)) {
                    nuevos++;
                    total = total.add(CalendarioCuotas.repartir(cuota.importe(), cuota.plazos(), n));
                }
            }
        }
        return new ResumenEmision(destinatarios.size(), nuevos, total, destinatarios.size() * cuota.plazos() - nuevos);
    }

    /** Hermanos de alta cuyo número o nombre encaja, para elegirlos en la selección (máx. 20). */
    @Transactional(readOnly = true)
    public List<HermanoCuotaExtra> buscarHermanos(String texto) {
        ContextoEntidad.entidadActivaObligatoria();
        String buscado = texto == null ? "" : texto.strip();
        if (buscado.length() < 2 || buscado.length() > 100) {
            return List.of();
        }
        Set<UUID> ids = censo.idsPorTexto(buscado);
        return censo.hermanosParaCuota().stream()
                .filter(h -> h.estado() == EstadoHermano.ACTIVO && ids.contains(h.id())).limit(20)
                .map(h -> new HermanoCuotaExtra(h.id(), h.numero(), h.nombreCompleto())).toList();
    }

    /** Convocatorias celebradas que se pueden cobrar por asistencia, con cuántas cuotas las cobran ya (S49). */
    @Transactional(readOnly = true)
    public PaginaConvocatoriasCobrables convocatorias(int pagina) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (pagina < 0) {
            throw new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
        }
        PaginaConvocatoriasCelebradas p = asistencia.celebradas(pagina);
        List<UUID> ids = p.elementos().stream().map(c -> c.id()).toList();
        Map<UUID, Integer> cuotasPor = ids.isEmpty() ? Map.of() : jdbc.sql("""
                SELECT convocatoria_id, count(*) FROM cuota_extraordinaria
                 WHERE entidad_id = :e AND convocatoria_id IN (:ids) GROUP BY convocatoria_id""")
                .param("e", entidad).param("ids", ids)
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), rs.getInt(2))).list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        List<ConvocatoriaCobrable> elementos = p.elementos().stream().map(c -> new ConvocatoriaCobrable(c.id(),
                c.titulo(), c.fecha(), c.presentes(), cuotasPor.getOrDefault(c.id(), 0))).toList();
        return new PaginaConvocatoriasCobrables(elementos, p.pagina(), p.tamano(), p.total());
    }

    // --- Borrador -------------------------------------------------------------------------------

    @Transactional
    public VistaCuotaExtra crear(DatosCuotaExtra datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        UUID usuario = usuario();
        validar(datos);
        UUID id = insertar(entidad, usuario, datos, false, null);
        Map<String, Object> detalles = new LinkedHashMap<>(Map.of("importe", datos.importe().toPlainString(),
                "plazos", plazos(datos), "frecuencia", frecuencia(datos).name()));
        if (convocatoria(datos) != null) {
            detalles.put("convocatoria", convocatoria(datos).toString());
        }
        auditor.registrar("cuota_extra.crear", "cuota_extraordinaria", id, detalles);
        return vista(entidad, cargar(entidad, id));
    }

    /**
     * Cobra la cuota de ingreso a un hermano (S50): una cuota extraordinaria suya, ya emitida. Con el mismo bloqueo
     * que las demás emisiones; si el hermano tiene otras cuotas de ingreso que las vistas, {@code 409}.
     */
    @Transactional
    public ResumenEmision cobrarIngreso(UUID hermanoId, DatosCobroIngreso datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        UUID usuario = usuario();
        numerador.bloquear(entidad);
        HermanoCuota hermano = censo.hermanoParaCuota(hermanoId)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        if (hermano.estado() != EstadoHermano.ACTIVO) {
            throw new ExcepcionNegocio(CodigoError.YA_DE_BAJA);
        }
        if (ingresosDe(entidad, hermanoId).size() != datos.previas()) {
            throw new ExcepcionNegocio(CodigoError.INGRESO_YA_COBRADO);
        }
        DatosCuotaExtra cuota = new DatosCuotaExtra(datos.concepto(), null, datos.importe(), datos.primerCobro(),
                datos.plazos(), datos.frecuencia(), AlcanceCuotaExtra.HERMANOS, null, List.of(hermanoId), null, null);
        validar(cuota);
        UUID id = insertar(entidad, usuario, cuota, true, datos.formaPago());
        marcarEmitida(entidad, id, usuario);
        ResumenEmision resumen = crearRecibos(entidad, usuario, cargar(entidad, id), List.of(hermano));
        auditor.registrar("cuota_ingreso.cobrar", "hermano", hermanoId,
                Map.of("cuota", id.toString(), "importe", datos.importe().toPlainString(), "plazos", datos.plazos(),
                        "frecuencia", datos.frecuencia().name(), "recibos", resumen.recibos()));
        return resumen;
    }

    /** Cuotas de ingreso emitidas de un hermano, de la más reciente a la más antigua. */
    @Transactional(readOnly = true)
    public List<ResumenCuotaExtra> ingresosDe(UUID hermanoId) {
        return ingresosDe(ContextoEntidad.entidadActivaObligatoria(), hermanoId);
    }

    /** Hermanos con alguna cuota de ingreso, emitida o en borrador. */
    @Transactional(readOnly = true)
    public Set<UUID> hermanosConIngreso() {
        return new HashSet<>(jdbc.sql("""
                SELECT h.hermano_id FROM cuota_extraordinaria_hermano h
                  JOIN cuota_extraordinaria c ON c.entidad_id = h.entidad_id AND c.id = h.cuota_extraordinaria_id
                 WHERE h.entidad_id = :e AND c.ingreso""")
                .param("e", ContextoEntidad.entidadActivaObligatoria()).query(UUID.class).list());
    }

    private List<ResumenCuotaExtra> ingresosDe(UUID entidad, UUID hermanoId) {
        return jdbc.sql(SELECT_RESUMEN + " " + """
                WHERE c.entidad_id = :e AND c.ingreso AND c.estado = 'EMITIDA'
                   AND EXISTS (SELECT 1 FROM cuota_extraordinaria_hermano x WHERE x.entidad_id = c.entidad_id
                                AND x.cuota_extraordinaria_id = c.id AND x.hermano_id = :h)
                 ORDER BY c.fecha_cargo DESC, c.id""")
                .param("e", entidad).param("h", hermanoId).query(CuotasExtraordinariasService::resumen).list();
    }

    private UUID insertar(UUID entidad, UUID usuario, DatosCuotaExtra datos, boolean ingreso, FormaPago formaPago) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO cuota_extraordinaria (id, entidad_id, concepto, descripcion, importe, fecha_cargo,
                    plazos, frecuencia, alcance, ingreso, forma_pago, convocatoria_id, creado_por)
                VALUES (:id, :e, :c, :d, :i, :f, :p, :fr, :a, :in, :fp, :cv, :u)""")
                .param("id", id).param("e", entidad).param("c", datos.concepto().strip())
                .param("d", limpiar(datos.descripcion())).param("i", datos.importe()).param("f", datos.fechaCargo())
                .param("p", plazos(datos)).param("fr", frecuencia(datos).name()).param("a", datos.alcance().name())
                .param("in", ingreso).param("fp", formaPago == null ? null : formaPago.name())
                .param("cv", convocatoria(datos)).param("u", usuario).update();
        guardarSeleccion(entidad, id, datos);
        return id;
    }

    @Transactional
    public VistaCuotaExtra editar(UUID id, DatosCuotaExtra datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        numerador.bloquear(entidad);
        Cuota actual = cargar(entidad, id);
        if (datos.version() == null || datos.version() != actual.version()) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO);
        }
        if (actual.estado() == EstadoCuotaExtra.EMITIDA) {
            boolean igual = actual.concepto().equals(datos.concepto().strip())
                    && actual.importe().compareTo(datos.importe()) == 0
                    && actual.fechaCargo().equals(datos.fechaCargo()) && actual.plazos() == plazos(datos)
                    && actual.frecuencia() == frecuencia(datos) && actual.alcance() == datos.alcance()
                    && Objects.equals(actual.convocatoriaId(), convocatoria(datos));
            if (!igual) {
                throw new ExcepcionNegocio(CodigoError.CUOTA_EMITIDA);
            }
            jdbc.sql("UPDATE cuota_extraordinaria SET descripcion = :d, version = version + 1 WHERE entidad_id = :e AND id = :id")
                    .param("d", limpiar(datos.descripcion())).param("e", entidad).param("id", id).update();
        } else {
            validar(datos);
            if (actual.ingreso()) {
                comprobarMismoHermano(entidad, id, datos);
            }
            jdbc.sql("""
                    UPDATE cuota_extraordinaria SET concepto = :c, descripcion = :d, importe = :i, fecha_cargo = :f,
                        plazos = :p, frecuencia = :fr, alcance = :a, convocatoria_id = :cv, version = version + 1
                     WHERE entidad_id = :e AND id = :id""")
                    .param("c", datos.concepto().strip()).param("d", limpiar(datos.descripcion()))
                    .param("i", datos.importe()).param("f", datos.fechaCargo()).param("p", plazos(datos))
                    .param("fr", frecuencia(datos).name()).param("a", datos.alcance().name())
                    .param("cv", convocatoria(datos)).param("e", entidad).param("id", id).update();
            guardarSeleccion(entidad, id, datos);
        }
        auditor.registrar("cuota_extra.editar", "cuota_extraordinaria", id, Map.of("estado", actual.estado().name()));
        return vista(entidad, cargar(entidad, id));
    }

    @Transactional
    public void borrar(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        numerador.bloquear(entidad);
        Cuota cuota = cargar(entidad, id);
        if (cuota.estado() != EstadoCuotaExtra.BORRADOR) {
            throw new ExcepcionNegocio(CodigoError.CUOTA_EMITIDA);
        }
        jdbc.sql("DELETE FROM cuota_extraordinaria WHERE entidad_id = :e AND id = :id").param("e", entidad)
                .param("id", id).update();
        auditor.registrar("cuota_extra.borrar", "cuota_extraordinaria", id, Map.of("concepto", cuota.concepto()));
    }

    // --- Emisión --------------------------------------------------------------------------------

    /** Emite la cuota: crea los recibos que falten. Repetirla no duplica nada. */
    @Transactional
    public ResumenEmision emitir(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        UUID usuario = usuario();
        numerador.bloquear(entidad);
        Cuota cuota = cargar(entidad, id);
        comprobarEjercicio(cuota.fechaCargo());
        if (cuota.estado() == EstadoCuotaExtra.BORRADOR) {
            // La entidad puede haber bajado el máximo desde que se preparó el borrador.
            CuotaService.validarDuracion(cuota.plazos(), cuota.frecuencia(), cuotas.cuotaIngreso().duracionMaxima());
        }
        List<HermanoCuota> destinatarios;
        if (cuota.estado() == EstadoCuotaExtra.BORRADOR && cuota.alcance() == AlcanceCuotaExtra.ASISTENTES) {
            destinatarios = candidatos(entidad, cuota, presentesCelebrada(cuota.convocatoriaId()));
        } else {
            destinatarios = destinatarios(entidad, cuota);
        }
        if (destinatarios.isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.SELECCION_VACIA);
        }
        if (cuota.estado() == EstadoCuotaExtra.BORRADOR) {
            // Desde ahora la lista de hermanos es la de los asignados (no cambia aunque cambie el censo).
            for (HermanoCuota h : destinatarios) {
                insertarHermano(entidad, id, h.id());
            }
            marcarEmitida(entidad, id, usuario);
        }
        ResumenEmision resumen = crearRecibos(entidad, usuario, cuota, destinatarios);
        Map<String, Object> detalles = new LinkedHashMap<>(Map.of("recibos", resumen.recibos(),
                "total", resumen.total().toPlainString()));
        if (cuota.convocatoriaId() != null) {
            detalles.put("convocatoria", cuota.convocatoriaId().toString());
        }
        auditor.registrar("cuota_extra.emitir", "cuota_extraordinaria", id, detalles);
        return resumen;
    }

    /**
     * Añade a una cuota cobrada por asistencia los presentes que cumplen y aún no la tienen (por ejemplo, tras
     * corregir la lista) y emite solo sus recibos (S49). Repetirlo no duplica.
     */
    @Transactional
    public ResumenEmision anadirFaltantes(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        UUID usuario = usuario();
        numerador.bloquear(entidad);
        Cuota cuota = cargar(entidad, id);
        if (cuota.alcance() != AlcanceCuotaExtra.ASISTENTES) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO, "Esta cuota no se cobra por asistencia.");
        }
        if (cuota.estado() != EstadoCuotaExtra.EMITIDA) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO, "Primero hay que emitir la cuota extraordinaria.");
        }
        PresentesConvocatoria presentes = presentesCelebrada(cuota.convocatoriaId());
        List<HermanoCuota> nuevos = faltantes(entidad, cuota, presentes);
        for (HermanoCuota h : nuevos) {
            insertarHermano(entidad, id, h.id());
        }
        ResumenEmision resumen = crearRecibos(entidad, usuario, cuota, nuevos);
        auditor.registrar("cuota_extra.anadir", "cuota_extraordinaria", id,
                Map.of("hermanos", nuevos.size(), "recibos", resumen.recibos(), "total", resumen.total().toPlainString(),
                        "convocatoria", cuota.convocatoriaId().toString()));
        return resumen;
    }

    /** Presentes de la convocatoria con la asistencia cerrada, bloqueándola hasta el final de la transacción. */
    private PresentesConvocatoria presentesCelebrada(UUID convocatoriaId) {
        PresentesConvocatoria presentes = asistencia.presentesBloqueando(convocatoriaId)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.CONVOCATORIA_NO_ENCONTRADA));
        if (!presentes.celebrada()) {
            throw new ExcepcionNegocio(CodigoError.ASISTENCIA_ABIERTA);
        }
        return presentes;
    }

    /** Presentes con ficha, de alta y de las categorías elegidas (todas si no se eligió ninguna). */
    private List<HermanoCuota> candidatos(UUID entidad, Cuota cuota, PresentesConvocatoria presentes) {
        Set<UUID> ids = new HashSet<>(presentes.hermanos());
        Set<UUID> cats = categoriasDe(entidad, cuota.id());
        return censo.hermanosParaCuota().stream()
                .filter(h -> h.estado() == EstadoHermano.ACTIVO && ids.contains(h.id())
                        && (cats.isEmpty() || cats.contains(h.categoriaId())))
                .toList();
    }

    private List<HermanoCuota> faltantes(UUID entidad, Cuota cuota, PresentesConvocatoria presentes) {
        Set<UUID> yaAsignados = asignados(entidad, cuota.id());
        return candidatos(entidad, cuota, presentes).stream().filter(h -> !yaAsignados.contains(h.id())).toList();
    }

    /** Borra los recibos y vuelve a borrador, mientras todos sigan pendientes. */
    @Transactional
    public void retirar(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        numerador.bloquear(entidad);
        Cuota cuota = cargar(entidad, id);
        if (cuota.estado() != EstadoCuotaExtra.EMITIDA) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO, "Esta cuota extraordinaria no está emitida.");
        }
        comprobarPendientes(entidad, id, null);
        int borrados = jdbc.sql("DELETE FROM recibo WHERE entidad_id = :e AND cuota_extraordinaria_id = :id")
                .param("e", entidad).param("id", id).update();
        if (cuota.alcance() != AlcanceCuotaExtra.HERMANOS) {
            jdbc.sql("DELETE FROM cuota_extraordinaria_hermano WHERE entidad_id = :e AND cuota_extraordinaria_id = :id")
                    .param("e", entidad).param("id", id).update();
        }
        jdbc.sql("""
                UPDATE cuota_extraordinaria SET estado = 'BORRADOR', emitida = NULL, emitida_por = NULL,
                    version = version + 1 WHERE entidad_id = :e AND id = :id""")
                .param("e", entidad).param("id", id).update();
        auditor.registrar("cuota_extra.retirar", "cuota_extraordinaria", id, Map.of("recibos", borrados));
    }

    /** Añade hermanos a una cuota emitida y emite solo sus recibos. */
    @Transactional
    public ResumenEmision anadir(UUID id, List<UUID> pedidos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        UUID usuario = usuario();
        numerador.bloquear(entidad);
        Cuota cuota = cargar(entidad, id);
        if (cuota.estado() != EstadoCuotaExtra.EMITIDA) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO, "Primero hay que emitir la cuota extraordinaria.");
        }
        comprobarNoIngreso(cuota);
        List<HermanoCuota> nuevos = activosPedidos(pedidos);
        for (HermanoCuota h : nuevos) {
            insertarHermano(entidad, id, h.id());
        }
        ResumenEmision resumen = crearRecibos(entidad, usuario, cuota, nuevos);
        auditor.registrar("cuota_extra.anadir", "cuota_extraordinaria", id,
                Map.of("hermanos", nuevos.size(), "recibos", resumen.recibos(), "total", resumen.total().toPlainString()));
        return resumen;
    }

    /** Quita a un hermano de una cuota emitida y borra sus recibos si siguen pendientes. */
    @Transactional
    public void quitar(UUID id, UUID hermanoId) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        numerador.bloquear(entidad);
        Cuota cuota = cargar(entidad, id);
        if (cuota.estado() != EstadoCuotaExtra.EMITIDA) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO, "Primero hay que emitir la cuota extraordinaria.");
        }
        comprobarNoIngreso(cuota);
        boolean asignado = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM cuota_extraordinaria_hermano
                                WHERE entidad_id = :e AND cuota_extraordinaria_id = :id AND hermano_id = :h)""")
                .param("e", entidad).param("id", id).param("h", hermanoId).query(Boolean.class).single();
        if (!asignado) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        comprobarPendientes(entidad, id, hermanoId);
        int borrados = jdbc.sql("""
                DELETE FROM recibo WHERE entidad_id = :e AND cuota_extraordinaria_id = :id AND hermano_id = :h""")
                .param("e", entidad).param("id", id).param("h", hermanoId).update();
        jdbc.sql("""
                DELETE FROM cuota_extraordinaria_hermano
                 WHERE entidad_id = :e AND cuota_extraordinaria_id = :id AND hermano_id = :h""")
                .param("e", entidad).param("id", id).param("h", hermanoId).update();
        auditor.registrar("cuota_extra.quitar", "cuota_extraordinaria", id,
                Map.of("hermano", hermanoId.toString(), "recibos", borrados));
    }

    private void marcarEmitida(UUID entidad, UUID id, UUID usuario) {
        jdbc.sql("""
                UPDATE cuota_extraordinaria SET estado = 'EMITIDA', emitida = now(), emitida_por = :u,
                    version = version + 1 WHERE entidad_id = :e AND id = :id""")
                .param("u", usuario).param("e", entidad).param("id", id).update();
    }

    // --- Interior -------------------------------------------------------------------------------

    private ResumenEmision crearRecibos(UUID entidad, UUID usuario, Cuota cuota, List<HermanoCuota> destinatarios) {
        InicioEjercicio inicio = entidades.inicioEjercicio();
        Set<String> hechos = recibosExistentes(entidad, cuota.id());
        record Fila(HermanoCuota hermano, int plazo, LocalDate fecha, int ejercicio, int mes, BigDecimal importe) {
        }
        List<Fila> nuevas = new ArrayList<>();
        int yaExistian = 0;
        for (int n = 1; n <= cuota.plazos(); n++) {
            LocalDate fecha = cuota.fechaPlazo(n);
            int ejercicio = CalendarioCuotas.ejercicioDe(fecha, inicio);
            int mes = (int) Math.min(12, ChronoUnit.MONTHS.between(
                    CalendarioCuotas.inicio(ejercicio, inicio).withDayOfMonth(1), fecha.withDayOfMonth(1)) + 1);
            BigDecimal importe = CalendarioCuotas.repartir(cuota.importe(), cuota.plazos(), n);
            for (HermanoCuota h : destinatarios) {
                if (hechos.contains(h.id() + ":" + n)) {
                    yaExistian++;
                } else {
                    nuevas.add(new Fila(h, n, fecha, ejercicio, mes, importe));
                }
            }
        }
        BigDecimal total = nuevas.stream().map(Fila::importe).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (nuevas.isEmpty()) {
            return new ResumenEmision(destinatarios.size(), 0, total, yaExistian);
        }
        nuevas.sort(Comparator.comparingInt(Fila::plazo).thenComparingInt(f -> f.hermano().numero()));
        Map<Integer, List<Fila>> porEjercicio = nuevas.stream()
                .collect(Collectors.groupingBy(Fila::ejercicio, java.util.TreeMap::new, Collectors.toList()));
        List<Object[]> filas = new ArrayList<>();
        for (Map.Entry<Integer, List<Fila>> grupo : porEjercicio.entrySet()) {
            int primero = numerador.reservar(entidad, grupo.getKey(), grupo.getValue().size());
            int i = 0;
            for (Fila f : grupo.getValue()) {
                UUID pagador = f.hermano().pagadorId() == null ? f.hermano().id() : f.hermano().pagadorId();
                String concepto = cuota.plazos() == 1 ? cuota.concepto()
                        : cuota.concepto() + ", plazo " + f.plazo() + " de " + cuota.plazos();
                filas.add(new Object[] { UUID.randomUUID(), entidad, f.ejercicio(), primero + i++, cuota.id(),
                        f.hermano().id(), pagador, f.plazo(), cuota.plazos(), f.mes(), Date.valueOf(f.fecha()),
                        Date.valueOf(f.fecha()), concepto, f.importe(),
                        formaPago(cuota, f.hermano()).name(), usuario });
            }
        }
        plantilla.batchUpdate("""
                INSERT INTO recibo (id, entidad_id, ejercicio, numero, tipo, cuota_extraordinaria_id, hermano_id,
                    pagador_id, plazo, plazos, mes_inicio, fecha_inicio, fecha_fin, concepto, importe, forma_pago,
                    creado_por)
                VALUES (?, ?, ?, ?, 'EXTRAORDINARIA', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", filas);
        return new ResumenEmision(destinatarios.size(), nuevas.size(), total, yaExistian);
    }

    private Set<String> recibosExistentes(UUID entidad, UUID cuota) {
        return new HashSet<>(jdbc.sql("""
                SELECT hermano_id || ':' || plazo FROM recibo
                 WHERE entidad_id = :e AND cuota_extraordinaria_id = :id""")
                .param("e", entidad).param("id", cuota).query(String.class).list());
    }

    private void comprobarPendientes(UUID entidad, UUID cuota, UUID hermano) {
        boolean movimientos = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM recibo WHERE entidad_id = :e AND cuota_extraordinaria_id = :id
                                AND (estado <> 'PENDIENTE' OR importe_cobrado > 0
                                     OR EXISTS (SELECT 1 FROM cobro c WHERE c.entidad_id = recibo.entidad_id AND c.recibo_id = recibo.id)
                                     OR EXISTS (SELECT 1 FROM remesa_recibo rr
                                                 WHERE rr.entidad_id = recibo.entidad_id AND rr.recibo_id = recibo.id))
                                AND (CAST(:h AS uuid) IS NULL OR hermano_id = CAST(:h AS uuid)))""")
                .param("e", entidad).param("id", cuota).param("h", hermano).query(Boolean.class).single();
        if (movimientos) {
            throw new ExcepcionNegocio(CodigoError.RECIBOS_CON_MOVIMIENTOS);
        }
    }

    /** A quién se emite: una vez emitida, los asignados; en borrador, según el alcance. Solo hermanos de alta. */
    private List<HermanoCuota> destinatarios(UUID entidad, Cuota cuota) {
        List<HermanoCuota> activos = censo.hermanosParaCuota().stream()
                .filter(h -> h.estado() == EstadoHermano.ACTIVO).toList();
        if (cuota.estado() == EstadoCuotaExtra.EMITIDA || cuota.alcance() == AlcanceCuotaExtra.HERMANOS) {
            Set<UUID> ids = new HashSet<>(jdbc.sql("""
                    SELECT hermano_id FROM cuota_extraordinaria_hermano
                     WHERE entidad_id = :e AND cuota_extraordinaria_id = :id""")
                    .param("e", entidad).param("id", cuota.id()).query(UUID.class).list());
            return activos.stream().filter(h -> ids.contains(h.id())).toList();
        }
        if (cuota.alcance() == AlcanceCuotaExtra.TODOS) {
            return activos;
        }
        if (cuota.alcance() == AlcanceCuotaExtra.ASISTENTES) {
            // Vista previa del borrador, sin bloquear: emitir vuelve a leer la lista bloqueándola.
            return asistencia.presentes(cuota.convocatoriaId()).map(p -> candidatos(entidad, cuota, p)).orElse(List.of());
        }
        Set<UUID> cats = categoriasDe(entidad, cuota.id());
        return activos.stream().filter(h -> cats.contains(h.categoriaId())).toList();
    }

    private Set<UUID> categoriasDe(UUID entidad, UUID cuota) {
        return new HashSet<>(jdbc.sql("""
                SELECT categoria_cuota_id FROM cuota_extraordinaria_categoria
                 WHERE entidad_id = :e AND cuota_extraordinaria_id = :id""")
                .param("e", entidad).param("id", cuota).query(UUID.class).list());
    }

    private Set<UUID> asignados(UUID entidad, UUID cuota) {
        return new HashSet<>(jdbc.sql("""
                SELECT hermano_id FROM cuota_extraordinaria_hermano
                 WHERE entidad_id = :e AND cuota_extraordinaria_id = :id""")
                .param("e", entidad).param("id", cuota).query(UUID.class).list());
    }

    /** Hermanos pedidos: todos deben ser de la entidad y estar de alta (mismo error para ambos casos). */
    private List<HermanoCuota> activosPedidos(List<UUID> pedidos) {
        Set<UUID> ids = new LinkedHashSet<>(pedidos == null ? List.of() : pedidos);
        Map<UUID, HermanoCuota> activos = censo.hermanosParaCuota().stream()
                .filter(h -> h.estado() == EstadoHermano.ACTIVO)
                .collect(Collectors.toMap(HermanoCuota::id, h -> h));
        List<HermanoCuota> resultado = new ArrayList<>();
        for (UUID id : ids) {
            HermanoCuota h = activos.get(id);
            if (h == null) {
                throw new ExcepcionNegocio(CodigoError.HERMANO_NO_ENCONTRADO);
            }
            resultado.add(h);
        }
        return resultado;
    }

    private void validar(DatosCuotaExtra datos) {
        CuotaService.validarImporteExtra(datos.importe(), plazos(datos));
        CuotaService.validarDuracion(plazos(datos), frecuencia(datos), cuotas.cuotaIngreso().duracionMaxima());
        comprobarEjercicio(datos.fechaCargo());
        if (datos.alcance() == AlcanceCuotaExtra.CATEGORIAS && (datos.categorias() == null || datos.categorias().isEmpty())) {
            throw ExcepcionNegocio.campoInvalido("categorias", "Elige al menos una categoría.");
        }
        if (datos.alcance() == AlcanceCuotaExtra.HERMANOS && (datos.hermanos() == null || datos.hermanos().isEmpty())) {
            throw ExcepcionNegocio.campoInvalido("hermanos", "Elige al menos un hermano.");
        }
        if (datos.alcance() == AlcanceCuotaExtra.ASISTENTES) {
            if (datos.convocatoriaId() == null) {
                throw ExcepcionNegocio.campoInvalido("convocatoriaId", "Elige la convocatoria.");
            }
            if (asistencia.presentes(datos.convocatoriaId()).isEmpty()) {
                throw new ExcepcionNegocio(CodigoError.CONVOCATORIA_NO_ENCONTRADA);
            }
        }
        if (conCategorias(datos)) {
            Set<UUID> propias = categorias.listar().stream().map(c -> c.id()).collect(Collectors.toSet());
            if (!propias.containsAll(datos.categorias())) {
                throw new ExcepcionNegocio(CodigoError.CATEGORIA_NO_ENCONTRADA);
            }
        }
        if (datos.alcance() == AlcanceCuotaExtra.HERMANOS) {
            activosPedidos(datos.hermanos());
        }
    }

    /** El primer cobro, en el ejercicio actual o uno contiguo; los plazos siguientes pueden caer más allá (S50). */
    private void comprobarEjercicio(LocalDate fechaCargo) {
        cuotas.ejercicioValido(CalendarioCuotas.ejercicioDe(fechaCargo, entidades.inicioEjercicio()));
    }

    /** Una cuota de ingreso es de un solo hermano: no se le añaden ni se le quitan (se retira la emisión). */
    private static void comprobarNoIngreso(Cuota cuota) {
        if (cuota.ingreso()) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO,
                    "La cuota de ingreso es de un solo hermano: para deshacerla, retira la emisión.");
        }
    }

    private void comprobarMismoHermano(UUID entidad, UUID id, DatosCuotaExtra datos) {
        List<UUID> actuales = jdbc.sql("""
                SELECT hermano_id FROM cuota_extraordinaria_hermano
                 WHERE entidad_id = :e AND cuota_extraordinaria_id = :id""")
                .param("e", entidad).param("id", id).query(UUID.class).list();
        if (datos.alcance() != AlcanceCuotaExtra.HERMANOS || !new HashSet<>(actuales).equals(new HashSet<>(datos.hermanos()))) {
            throw ExcepcionNegocio.campoInvalido("hermanos", "La cuota de ingreso no puede cambiar de hermano.");
        }
    }

    /** La elegida para la cuota (S50) o, sin elegir, domiciliada si quien paga tiene mandato vigente. */
    private static FormaPago formaPago(Cuota cuota, HermanoCuota hermano) {
        if (cuota.formaPago() != null) {
            return cuota.formaPago();
        }
        return hermano.pagadorConMandato() ? FormaPago.DOMICILIACION : FormaPago.VENTANILLA;
    }

    /** Añade el nombre del hermano a las cuotas de ingreso de la lista. */
    private List<ResumenCuotaExtra> conNombres(List<ResumenCuotaExtra> filas) {
        List<UUID> deIngreso = filas.stream().filter(ResumenCuotaExtra::ingreso).map(ResumenCuotaExtra::id).toList();
        if (deIngreso.isEmpty()) {
            return filas;
        }
        Map<UUID, UUID> hermanos = jdbc.sql("""
                SELECT cuota_extraordinaria_id, hermano_id FROM cuota_extraordinaria_hermano
                 WHERE entidad_id = :e AND cuota_extraordinaria_id IN (:ids)""")
                .param("e", ContextoEntidad.entidadActivaObligatoria()).param("ids", deIngreso)
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class))).list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a));
        Map<UUID, String> nombres = referencias.referencias(new HashSet<>(hermanos.values())).stream()
                .collect(Collectors.toMap(HermanoReferencia::id, CuotasExtraordinariasService::nombre));
        return filas.stream().map(f -> f.ingreso() ? f.conHermano(nombres.get(hermanos.get(f.id()))) : f).toList();
    }

    private void guardarSeleccion(UUID entidad, UUID id, DatosCuotaExtra datos) {
        jdbc.sql("DELETE FROM cuota_extraordinaria_categoria WHERE entidad_id = :e AND cuota_extraordinaria_id = :id")
                .param("e", entidad).param("id", id).update();
        jdbc.sql("DELETE FROM cuota_extraordinaria_hermano WHERE entidad_id = :e AND cuota_extraordinaria_id = :id")
                .param("e", entidad).param("id", id).update();
        if (conCategorias(datos)) {
            for (UUID c : new LinkedHashSet<>(datos.categorias())) {
                jdbc.sql("""
                        INSERT INTO cuota_extraordinaria_categoria (entidad_id, cuota_extraordinaria_id, categoria_cuota_id)
                        VALUES (:e, :id, :c)""").param("e", entidad).param("id", id).param("c", c).update();
            }
        } else if (datos.alcance() == AlcanceCuotaExtra.HERMANOS) {
            for (UUID h : new LinkedHashSet<>(datos.hermanos())) {
                insertarHermano(entidad, id, h);
            }
        }
    }

    private void insertarHermano(UUID entidad, UUID cuota, UUID hermano) {
        jdbc.sql("""
                INSERT INTO cuota_extraordinaria_hermano (entidad_id, cuota_extraordinaria_id, hermano_id)
                VALUES (:e, :id, :h) ON CONFLICT DO NOTHING""")
                .param("e", entidad).param("id", cuota).param("h", hermano).update();
    }

    private Cuota cargar(UUID entidad, UUID id) {
        return jdbc.sql("""
                SELECT id, concepto, descripcion, importe, fecha_cargo, plazos, alcance, estado, version, frecuencia,
                       ingreso, forma_pago, convocatoria_id
                  FROM cuota_extraordinaria WHERE entidad_id = :e AND id = :id""")
                .param("e", entidad).param("id", id)
                .query((rs, n) -> new Cuota(rs.getObject("id", UUID.class), rs.getString("concepto"),
                        rs.getString("descripcion"), rs.getBigDecimal("importe"),
                        rs.getObject("fecha_cargo", LocalDate.class), rs.getInt("plazos"),
                        AlcanceCuotaExtra.valueOf(rs.getString("alcance")),
                        EstadoCuotaExtra.valueOf(rs.getString("estado")), rs.getLong("version"),
                        Fraccionamiento.valueOf(rs.getString("frecuencia")), rs.getBoolean("ingreso"),
                        rs.getString("forma_pago") == null ? null : FormaPago.valueOf(rs.getString("forma_pago")),
                        rs.getObject("convocatoria_id", UUID.class)))
                .optional().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static final String SELECT_RESUMEN = """
            SELECT c.id, c.concepto, c.importe, c.fecha_cargo, c.plazos, c.alcance, c.estado, c.frecuencia, c.ingreso,
                   (SELECT count(*) FROM cuota_extraordinaria_hermano h
                     WHERE h.entidad_id = c.entidad_id AND h.cuota_extraordinaria_id = c.id) AS hermanos,
                   (SELECT count(*) FROM recibo r
                     WHERE r.entidad_id = c.entidad_id AND r.cuota_extraordinaria_id = c.id) AS recibos,
                   (SELECT coalesce(sum(r.importe), 0) FROM recibo r
                     WHERE r.entidad_id = c.entidad_id AND r.cuota_extraordinaria_id = c.id) AS total
              FROM cuota_extraordinaria c""";

    private static ResumenCuotaExtra resumen(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new ResumenCuotaExtra(rs.getObject("id", UUID.class), rs.getString("concepto"),
                rs.getBigDecimal("importe"), rs.getObject("fecha_cargo", LocalDate.class), rs.getInt("plazos"),
                AlcanceCuotaExtra.valueOf(rs.getString("alcance")), EstadoCuotaExtra.valueOf(rs.getString("estado")),
                rs.getInt("hermanos"), rs.getInt("recibos"), rs.getBigDecimal("total"),
                Fraccionamiento.valueOf(rs.getString("frecuencia")), rs.getBoolean("ingreso"), null);
    }

    private VistaCuotaExtra vista(UUID entidad, Cuota cuota) {
        ResumenCuotaExtra resumen = jdbc.sql(SELECT_RESUMEN + " WHERE c.entidad_id = :e AND c.id = :id")
                .param("e", entidad).param("id", cuota.id()).query(CuotasExtraordinariasService::resumen).single();
        List<UUID> cats = jdbc.sql("""
                SELECT categoria_cuota_id FROM cuota_extraordinaria_categoria
                 WHERE entidad_id = :e AND cuota_extraordinaria_id = :id""")
                .param("e", entidad).param("id", cuota.id()).query(UUID.class).list();
        List<UUID> ids = jdbc.sql("""
                SELECT hermano_id FROM cuota_extraordinaria_hermano
                 WHERE entidad_id = :e AND cuota_extraordinaria_id = :id""")
                .param("e", entidad).param("id", cuota.id()).query(UUID.class).list();
        List<HermanoCuotaExtra> hermanos = referencias.referencias(ids).stream()
                .map(r -> new HermanoCuotaExtra(r.id(), r.numero(), nombre(r))).toList();
        return new VistaCuotaExtra(conNombres(List.of(resumen)).get(0), cuota.descripcion(), cats, hermanos,
                cuota.version(), cuota.alcance() == AlcanceCuotaExtra.ASISTENTES ? asistencia(entidad, cuota) : null);
    }

    /** La convocatoria de una cuota por asistencia y quién queda fuera (S49). */
    private AsistenciaCuotaExtra asistencia(UUID entidad, Cuota cuota) {
        PresentesConvocatoria p = asistencia.presentes(cuota.convocatoriaId()).orElse(null);
        if (p == null) {
            return new AsistenciaCuotaExtra(cuota.convocatoriaId(), null, null, false, 0, 0, 0, 0, List.of(),
                    List.of(), List.of());
        }
        Set<UUID> ids = new HashSet<>(p.hermanos());
        Set<UUID> cats = categoriasDe(entidad, cuota.id());
        List<HermanoCuota> fichas = censo.hermanosParaCuota().stream().filter(h -> ids.contains(h.id())).toList();
        int deBaja = (int) fichas.stream().filter(h -> h.estado() != EstadoHermano.ACTIVO).count();
        int otraCategoria = (int) fichas.stream().filter(h -> h.estado() == EstadoHermano.ACTIVO
                && !cats.isEmpty() && !cats.contains(h.categoriaId())).count();
        List<HermanoCuotaExtra> faltan = cuota.estado() == EstadoCuotaExtra.EMITIDA && p.celebrada()
                ? faltantes(entidad, cuota, p).stream()
                        .map(h -> new HermanoCuotaExtra(h.id(), h.numero(), h.nombreCompleto())).toList()
                : List.of();
        List<UUID> cobrados = jdbc.sql("""
                SELECT hermano_id FROM recibo WHERE entidad_id = :e AND cuota_extraordinaria_id = :id
                 GROUP BY hermano_id HAVING bool_and(estado IN ('COBRADO', 'ANULADO'))""")
                .param("e", entidad).param("id", cuota.id()).query(UUID.class).list();
        List<UUID> enRemesa = jdbc.sql("""
                SELECT DISTINCT hermano_id FROM recibo
                 WHERE entidad_id = :e AND cuota_extraordinaria_id = :id AND estado = 'REMESADO'""")
                .param("e", entidad).param("id", cuota.id()).query(UUID.class).list();
        return new AsistenciaCuotaExtra(p.id(), p.titulo(), p.fecha(), p.celebrada(), p.hermanos().size(),
                p.presentesSinFicha(), deBaja, otraCategoria, faltan, cobrados, enRemesa);

    }

    private static String nombre(HermanoReferencia r) {
        return (r.nombre() + " " + r.apellido1()
                + (r.apellido2() == null || r.apellido2().isBlank() ? "" : " " + r.apellido2())).trim();
    }

    private static UUID convocatoria(DatosCuotaExtra datos) {
        return datos.alcance() == AlcanceCuotaExtra.ASISTENTES ? datos.convocatoriaId() : null;
    }

    /** Las de alcance por categorías y, como filtro opcional, las de asistentes (S49). */
    private static boolean conCategorias(DatosCuotaExtra datos) {
        return datos.alcance() == AlcanceCuotaExtra.CATEGORIAS
                || (datos.alcance() == AlcanceCuotaExtra.ASISTENTES && datos.categorias() != null
                        && !datos.categorias().isEmpty());
    }

    private static int plazos(DatosCuotaExtra datos) {
        return datos.plazos() == null ? 1 : datos.plazos();
    }

    private static Fraccionamiento frecuencia(DatosCuotaExtra datos) {
        return datos.frecuencia() == null ? Fraccionamiento.MENSUAL : datos.frecuencia();
    }

    private static String limpiar(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }

    private static UUID usuario() {
        return ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
    }
}

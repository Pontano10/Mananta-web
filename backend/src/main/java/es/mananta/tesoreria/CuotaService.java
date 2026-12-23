package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.CategoriasCuotaService;
import es.mananta.censo.CuotasCensoService;
import es.mananta.censo.api.CategoriaCuotaResumen;
import es.mananta.censo.api.HermanoCuota;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.InicioEjercicio;
import es.mananta.tesoreria.api.CuotaHermano;
import es.mananta.tesoreria.api.CuotaIngresoVista;
import es.mananta.tesoreria.api.CuotasVista;
import es.mananta.tesoreria.api.DatosConfiguracionCuota;
import es.mananta.tesoreria.api.DatosCuotaIngreso;
import es.mananta.tesoreria.api.DatosImportes;
import es.mananta.tesoreria.api.Fraccionamiento;
import es.mananta.tesoreria.api.ImporteCategoria;
import es.mananta.tesoreria.api.ReciboVista;

/**
 * Cuota ordinaria de la entidad activa (S27): cuota anual por categoría y ejercicio, fraccionamiento de
 * la entidad y propio de cada hermano. La entidad sale siempre del contexto validado en el servidor.
 */
@Service
public class CuotaService {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final JdbcClient jdbc;
    private final CategoriasCuotaService categorias;
    private final CuotasCensoService censo;
    private final EntidadService entidades;
    private final RecibosService recibos;
    private final Auditor auditor;

    CuotaService(JdbcClient jdbc, CategoriasCuotaService categorias, CuotasCensoService censo,
            EntidadService entidades, RecibosService recibos, Auditor auditor) {
        this.jdbc = jdbc;
        this.categorias = categorias;
        this.censo = censo;
        this.entidades = entidades;
        this.recibos = recibos;
        this.auditor = auditor;
    }

    /** Ejercicio que corresponde a hoy en la entidad activa. */
    int ejercicioActual() {
        return CalendarioCuotas.ejercicioDe(LocalDate.now(MADRID), entidades.inicioEjercicio());
    }

    /** {@code 400 periodo_no_valido} si el ejercicio no es el actual, el anterior o el siguiente. */
    int ejercicioValido(Integer ejercicio) {
        int actual = ejercicioActual();
        if (ejercicio == null) {
            return actual;
        }
        if (Math.abs(ejercicio - actual) > 1) {
            throw new ExcepcionNegocio(CodigoError.PERIODO_NO_VALIDO);
        }
        return ejercicio;
    }

    Fraccionamiento fraccionamientoEntidad() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return jdbc.sql("SELECT fraccionamiento FROM cuota_configuracion WHERE entidad_id = :e")
                .param("e", entidad).query(String.class).optional().map(Fraccionamiento::valueOf)
                .orElse(Fraccionamiento.ANUAL);
    }

    boolean prorrateoAltas() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return jdbc.sql("SELECT prorrateo_altas FROM cuota_configuracion WHERE entidad_id = :e")
                .param("e", entidad).query(Boolean.class).optional().orElse(false);
    }

    /** Cuota de ingreso y duración máxima de los plazos (S50); los valores iniciales si no se ha configurado nada. */
    CuotaIngresoVista cuotaIngreso() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return jdbc.sql("""
                SELECT ingreso_activa, ingreso_concepto, ingreso_importe, ingreso_frecuencia, ingreso_plazos,
                       duracion_maxima_meses FROM cuota_configuracion WHERE entidad_id = :e""")
                .param("e", entidad)
                .query((rs, n) -> new CuotaIngresoVista(rs.getBoolean(1), rs.getString(2), rs.getBigDecimal(3),
                        Fraccionamiento.valueOf(rs.getString(4)), rs.getInt(5), rs.getInt(6)))
                .optional().orElse(new CuotaIngresoVista(false, "Cuota de ingreso", null, Fraccionamiento.MENSUAL, 1, 12));
    }

    /** {@code 422} si el pago dura más de {@code maximo} meses (un solo pago siempre cabe). */
    static void validarDuracion(int plazos, Fraccionamiento frecuencia, int maximo) {
        if (plazos > 1 && plazos * frecuencia.mesesPlazo() > maximo) {
            throw ExcepcionNegocio.campoInvalido("plazos",
                    "El pago puede durar como mucho " + maximo + " meses: elige menos plazos.");
        }
    }

    static void validarImporteExtra(BigDecimal importe, int plazos) {
        if (importe.compareTo(new BigDecimal("0.01")) < 0 || importe.compareTo(new BigDecimal("9999.99")) > 0
                || importe.stripTrailingZeros().scale() > 2) {
            throw ExcepcionNegocio.campoInvalido("importe", "El importe debe estar entre 0,01 y 9.999,99 euros.");
        }
        if (importe.compareTo(new BigDecimal("0.01").multiply(BigDecimal.valueOf(plazos))) < 0) {
            throw ExcepcionNegocio.campoInvalido("importe",
                    "Con " + plazos + " plazos el importe debe ser de al menos " + plazos + " céntimos.");
        }
    }

    Map<UUID, BigDecimal> importes(int ejercicio) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Map<UUID, BigDecimal> mapa = new HashMap<>();
        jdbc.sql("SELECT categoria_cuota_id, importe_anual FROM cuota_importe WHERE entidad_id = :e AND ejercicio = :j")
                .param("e", entidad).param("j", ejercicio)
                .query((rs, n) -> {
                    mapa.put(rs.getObject(1, UUID.class), rs.getBigDecimal(2));
                    return 0;
                }).list();
        return mapa;
    }

    Map<UUID, Fraccionamiento> fraccionamientosPropios() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Map<UUID, Fraccionamiento> mapa = new HashMap<>();
        jdbc.sql("SELECT hermano_id, fraccionamiento FROM cuota_fraccionamiento_hermano WHERE entidad_id = :e")
                .param("e", entidad)
                .query((rs, n) -> {
                    mapa.put(rs.getObject(1, UUID.class), Fraccionamiento.valueOf(rs.getString(2)));
                    return 0;
                }).list();
        return mapa;
    }

    // Sin readOnly: la primera consulta de categorías de una entidad crea las iniciales (S17).
    @Transactional
    public CuotasVista ver(Integer ejercicioPedido) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        int ejercicio = ejercicioValido(ejercicioPedido);
        InicioEjercicio inicio = entidades.inicioEjercicio();
        Map<UUID, BigDecimal> importes = importes(ejercicio);
        List<ImporteCategoria> lista = categorias.listar().stream()
                .map(c -> new ImporteCategoria(c.id(), c.nombre(), c.activa(), importes.get(c.id()))).toList();
        boolean conRecibos = jdbc.sql("SELECT EXISTS (SELECT 1 FROM recibo WHERE entidad_id = :e AND ejercicio = :j AND tipo = 'ORDINARIA')")
                .param("e", entidad).param("j", ejercicio).query(Boolean.class).single();
        return new CuotasVista(ejercicio, CalendarioCuotas.etiqueta(ejercicio, inicio), ejercicioActual(),
                CalendarioCuotas.inicio(ejercicio, inicio), CalendarioCuotas.fin(ejercicio, inicio),
                fraccionamientoEntidad(), prorrateoAltas(), conRecibos, lista, cuotaIngreso());
    }

    @Transactional
    public CuotasVista configurar(DatosConfiguracionCuota datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        UUID usuario = ContextoEntidad.usuario().orElse(null);
        jdbc.sql("""
                INSERT INTO cuota_configuracion (entidad_id, fraccionamiento, prorrateo_altas, actualizado_por)
                VALUES (:e, :f, :p, :u)
                ON CONFLICT (entidad_id) DO UPDATE SET fraccionamiento = :f, prorrateo_altas = :p,
                    actualizado = now(), actualizado_por = :u""")
                .param("e", entidad).param("f", datos.fraccionamiento().name()).param("p", datos.prorrateoAltas())
                .param("u", usuario).update();
        auditor.registrar("cuota.configurar", "cuota_configuracion", entidad,
                Map.of("fraccionamiento", datos.fraccionamiento().name(), "prorrateoAltas", datos.prorrateoAltas()));
        return ver(null);
    }

    /** Cuota de ingreso y duración máxima de los plazos (S50). No cambia nada de lo ya emitido. */
    @Transactional
    public CuotasVista configurarIngreso(DatosCuotaIngreso datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (datos.importe() == null && datos.activa()) {
            throw ExcepcionNegocio.campoInvalido("importe", "Escribe el importe de la cuota de ingreso.");
        }
        if (datos.importe() != null) {
            validarImporteExtra(datos.importe(), datos.plazos());
        }
        validarDuracion(datos.plazos(), datos.frecuencia(), datos.duracionMaxima());
        jdbc.sql("""
                INSERT INTO cuota_configuracion (entidad_id, ingreso_activa, ingreso_concepto, ingreso_importe,
                    ingreso_frecuencia, ingreso_plazos, duracion_maxima_meses, actualizado_por)
                VALUES (:e, :a, :c, :i, :f, :p, :d, :u)
                ON CONFLICT (entidad_id) DO UPDATE SET ingreso_activa = EXCLUDED.ingreso_activa,
                    ingreso_concepto = EXCLUDED.ingreso_concepto, ingreso_importe = EXCLUDED.ingreso_importe,
                    ingreso_frecuencia = EXCLUDED.ingreso_frecuencia, ingreso_plazos = EXCLUDED.ingreso_plazos,
                    duracion_maxima_meses = EXCLUDED.duracion_maxima_meses, actualizado = now(),
                    actualizado_por = EXCLUDED.actualizado_por""")
                .param("e", entidad).param("a", datos.activa()).param("c", datos.concepto().strip())
                .param("i", datos.importe()).param("f", datos.frecuencia().name()).param("p", datos.plazos())
                .param("d", datos.duracionMaxima()).param("u", ContextoEntidad.usuario().orElse(null)).update();
        auditor.registrar("cuota_ingreso.configurar", "cuota_configuracion", entidad,
                Map.of("activa", datos.activa(), "importe",
                        datos.importe() == null ? "" : datos.importe().toPlainString(), "plazos", datos.plazos(),
                        "frecuencia", datos.frecuencia().name(), "duracionMaxima", datos.duracionMaxima()));
        return ver(null);
    }

    @Transactional
    public CuotasVista guardarImportes(int ejercicioPedido, DatosImportes datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        int ejercicio = ejercicioValido(ejercicioPedido);
        Set<UUID> conocidas = new HashSet<>();
        categorias.listar().forEach(c -> conocidas.add(c.id()));
        Set<UUID> vistas = new HashSet<>();
        for (DatosImportes.Importe importe : datos.importes()) {
            if (!conocidas.contains(importe.categoriaId())) {
                throw new ExcepcionNegocio(CodigoError.CATEGORIA_NO_ENCONTRADA);
            }
            if (!vistas.add(importe.categoriaId())) {
                throw ExcepcionNegocio.campoInvalido("importes", "Hay una categoría repetida.");
            }
        }
        for (DatosImportes.Importe importe : datos.importes()) {
            jdbc.sql("""
                    INSERT INTO cuota_importe (entidad_id, ejercicio, categoria_cuota_id, importe_anual)
                    VALUES (:e, :j, :c, :i)
                    ON CONFLICT (entidad_id, ejercicio, categoria_cuota_id) DO UPDATE SET importe_anual = :i""")
                    .param("e", entidad).param("j", ejercicio).param("c", importe.categoriaId())
                    .param("i", importe.importe()).update();
        }
        auditor.registrar("cuota.configurar", "cuota_importe", entidad,
                Map.of("ejercicio", ejercicio, "categorias", datos.importes().size()));
        return ver(ejercicio);
    }

    @Transactional
    public CuotasVista copiarDelAnterior(int ejercicioPedido) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        int ejercicio = ejercicioValido(ejercicioPedido);
        int copiadas = jdbc.sql("""
                INSERT INTO cuota_importe (entidad_id, ejercicio, categoria_cuota_id, importe_anual)
                SELECT entidad_id, :j, categoria_cuota_id, importe_anual FROM cuota_importe
                 WHERE entidad_id = :e AND ejercicio = :a
                ON CONFLICT (entidad_id, ejercicio, categoria_cuota_id) DO UPDATE SET importe_anual = EXCLUDED.importe_anual""")
                .param("e", entidad).param("j", ejercicio).param("a", ejercicio - 1).update();
        if (copiadas == 0) {
            throw new ExcepcionNegocio(CodigoError.SIN_IMPORTES_ANTERIORES);
        }
        auditor.registrar("cuota.configurar", "cuota_importe", entidad,
                Map.of("ejercicio", ejercicio, "copiadasDe", ejercicio - 1, "categorias", copiadas));
        return ver(ejercicio);
    }

    // --- Un hermano ------------------------------------------------------------------------------

    @Transactional
    public CuotaHermano deHermano(UUID hermanoId) {
        HermanoCuota hermano = censo.hermanoParaCuota(hermanoId)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        return vistaHermano(hermano);
    }

    @Transactional
    public CuotaHermano cambiarFraccionamiento(UUID hermanoId, Fraccionamiento nuevo) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        HermanoCuota hermano = censo.hermanoParaCuota(hermanoId)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        UUID usuario = ContextoEntidad.usuario().orElse(null);
        if (nuevo == null) {
            jdbc.sql("DELETE FROM cuota_fraccionamiento_hermano WHERE entidad_id = :e AND hermano_id = :h")
                    .param("e", entidad).param("h", hermanoId).update();
        } else {
            jdbc.sql("""
                    INSERT INTO cuota_fraccionamiento_hermano (entidad_id, hermano_id, fraccionamiento, actualizado_por)
                    VALUES (:e, :h, :f, :u)
                    ON CONFLICT (entidad_id, hermano_id) DO UPDATE SET fraccionamiento = :f, actualizado = now(),
                        actualizado_por = :u""")
                    .param("e", entidad).param("h", hermanoId).param("f", nuevo.name()).param("u", usuario).update();
        }
        auditor.registrar("cuota.fraccionamiento_hermano", "hermano", hermanoId,
                Map.of("fraccionamiento", nuevo == null ? "ENTIDAD" : nuevo.name()));
        return vistaHermano(hermano);
    }

    private CuotaHermano vistaHermano(HermanoCuota hermano) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        int ejercicio = ejercicioActual();
        InicioEjercicio inicio = entidades.inicioEjercicio();
        Fraccionamiento deLaEntidad = fraccionamientoEntidad();
        Fraccionamiento propio = jdbc.sql(
                "SELECT fraccionamiento FROM cuota_fraccionamiento_hermano WHERE entidad_id = :e AND hermano_id = :h")
                .param("e", entidad).param("h", hermano.id()).query(String.class).optional()
                .map(Fraccionamiento::valueOf).orElse(null);
        Optional<Fraccionamiento> emitido = jdbc.sql("""
                SELECT fraccionamiento FROM recibo WHERE entidad_id = :e AND hermano_id = :h AND ejercicio = :j
                 AND tipo = 'ORDINARIA' LIMIT 1""")
                .param("e", entidad).param("h", hermano.id()).param("j", ejercicio).query(String.class).optional()
                .map(Fraccionamiento::valueOf);
        Fraccionamiento aplicado = emitido.orElse(propio != null ? propio : deLaEntidad);
        String categoria = categorias.listar().stream().filter(c -> c.id().equals(hermano.categoriaId()))
                .map(CategoriaCuotaResumen::nombre).findFirst().orElse("");
        BigDecimal anual = importes(ejercicio).get(hermano.categoriaId());
        List<ReciboVista> lista = recibos.deHermano(hermano.id());
        return new CuotaHermano(hermano.id(), categoria, ejercicio, CalendarioCuotas.etiqueta(ejercicio, inicio),
                anual, deLaEntidad, propio, aplicado, emitido.isPresent(),
                hermano.estado() == es.mananta.censo.api.EstadoHermano.BAJA, lista);
    }
}

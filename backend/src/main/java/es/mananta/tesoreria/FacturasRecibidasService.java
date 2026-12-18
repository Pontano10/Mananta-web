package es.mananta.tesoreria;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.ContenidoFichero;
import es.mananta.comun.ficheros.FicheroInfo;
import es.mananta.comun.ficheros.PoliticaFicheros;
import es.mananta.comun.ficheros.ServicioFicheros;
import es.mananta.comun.ficheros.TipoFichero;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.tesoreria.api.ConfiguracionFacturas;
import es.mananta.tesoreria.api.DatosFactura;
import es.mananta.tesoreria.api.DatosPagoFactura;
import es.mananta.tesoreria.api.EstadoFactura;
import es.mananta.tesoreria.api.FacturaDetalle;
import es.mananta.tesoreria.api.FacturaVista;
import es.mananta.tesoreria.api.PaginaFacturas;
import es.mananta.tesoreria.api.PagoFacturaVista;
import es.mananta.tesoreria.api.ResumenVencimientos;
import es.mananta.tesoreria.api.TipoMovimiento;
import es.mananta.tesoreria.api.UsoCuenta;

/**
 * Facturas recibidas de proveedores (S34): registro con su fichero, vencimiento y estado de pago.
 * <ul>
 * <li>Pagar una factura (por el total y de una vez) registra el pago y apunta <b>un</b> gasto en el libro en la misma
 * transacción. La factura se bloquea ({@code FOR UPDATE}) y un índice único impide dos pagos vigentes, también con
 * peticiones simultáneas.</li>
 * <li>Deshacer un pago no toca el gasto original: deja una rectificación negativa con fecha de hoy y la factura vuelve
 * a pendiente.</li>
 * <li>Una factura pendiente se edita; pagada o anulada solo cambian la nota y el fichero.</li>
 * </ul>
 */
@Service
public class FacturasRecibidasService {

    static final int TAMANO_PAGINA = 50;
    static final int AVISO_POR_DEFECTO = 7;
    static final int DESCARGAS_POR_MINUTO = 60;
    static final String DESCARGAR = "factura.descargar";
    static final PoliticaFicheros POLITICA = new PoliticaFicheros("facturas", DataSize.ofMegabytes(10),
            java.util.Set.of(TipoFichero.PDF, TipoFichero.JPEG, TipoFichero.PNG));

    private final JdbcClient jdbc;
    private final ProveedoresService proveedores;
    private final CategoriasMovimientoService categorias;
    private final CuentasTesoreriaService cuentas;
    private final EjerciciosContablesService ejercicios;
    private final LibroService libro;
    private final ServicioFicheros ficheros;
    private final Auditor auditor;

    FacturasRecibidasService(JdbcClient jdbc, ProveedoresService proveedores, CategoriasMovimientoService categorias,
            CuentasTesoreriaService cuentas, EjerciciosContablesService ejercicios, LibroService libro,
            ServicioFicheros ficheros, Auditor auditor) {
        this.jdbc = jdbc;
        this.proveedores = proveedores;
        this.categorias = categorias;
        this.cuentas = cuentas;
        this.ejercicios = ejercicios;
        this.libro = libro;
        this.ficheros = ficheros;
        this.auditor = auditor;
    }

    // --- Lectura ----------------------------------------------------------------------------------

    private record Fila(FacturaVista vista, String nota, UUID ficheroId, String motivoAnulacion, Instant anulada) {
    }

    private static final String SELECT = """
            SELECT f.id, f.proveedor_id, p.nombre AS proveedor, f.numero, f.fecha_emision, f.fecha_vencimiento, f.concepto,
                   f.categoria_id, c.nombre AS categoria, f.importe, f.estado, f.fichero_id, f.nota, f.motivo_anulacion,
                   f.anulada, f.version
              FROM factura_recibida f
              JOIN proveedor p ON p.entidad_id = f.entidad_id AND p.id = f.proveedor_id
              JOIN categoria_movimiento c ON c.entidad_id = f.entidad_id AND c.id = f.categoria_id
            """;

    private static Fila fila(java.sql.ResultSet rs, LocalDate hoy, int dias) throws java.sql.SQLException {
        EstadoFactura estado = EstadoFactura.valueOf(rs.getString("estado"));
        LocalDate vencimiento = rs.getObject("fecha_vencimiento", LocalDate.class);
        boolean pendiente = estado == EstadoFactura.PENDIENTE;
        UUID fichero = rs.getObject("fichero_id", UUID.class);
        var anulada = rs.getObject("anulada", java.time.OffsetDateTime.class);
        FacturaVista vista = new FacturaVista(rs.getObject("id", UUID.class), rs.getObject("proveedor_id", UUID.class),
                rs.getString("proveedor"), rs.getString("numero"), rs.getObject("fecha_emision", LocalDate.class),
                vencimiento, rs.getString("concepto"), rs.getObject("categoria_id", UUID.class), rs.getString("categoria"),
                rs.getBigDecimal("importe"), estado, pendiente && vencimiento.isBefore(hoy),
                pendiente && !vencimiento.isBefore(hoy) && !vencimiento.isAfter(hoy.plusDays(dias)), fichero != null,
                rs.getLong("version"));
        return new Fila(vista, rs.getString("nota"), fichero, rs.getString("motivo_anulacion"),
                anulada == null ? null : anulada.toInstant());
    }

    /** Filtros de la lista; todos opcionales. */
    public record Filtro(EstadoFactura estado, UUID proveedor, boolean vencidas, boolean proximas, LocalDate desde,
            LocalDate hasta, String texto) {
    }

    @Transactional(readOnly = true)
    public PaginaFacturas listar(Filtro filtro, int pagina) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (pagina < 0) {
            throw ExcepcionNegocio.campoInvalido("pagina", "La página no puede ser negativa.");
        }
        LocalDate hoy = EjerciciosContablesService.hoy();
        int dias = diasTarjeta(entidad);
        StringBuilder donde = new StringBuilder(" WHERE f.entidad_id = :e");
        Map<String, Object> p = new HashMap<>();
        p.put("e", entidad);
        p.put("hoy", hoy);
        if (filtro.estado() != null) {
            donde.append(" AND f.estado = :estado");
            p.put("estado", filtro.estado().name());
        }
        if (filtro.proveedor() != null) {
            donde.append(" AND f.proveedor_id = :prov");
            p.put("prov", filtro.proveedor());
        }
        if (filtro.vencidas() && filtro.proximas()) {
            donde.append(" AND f.estado = 'PENDIENTE' AND f.fecha_vencimiento <= :limite");
            p.put("limite", hoy.plusDays(dias));
        } else if (filtro.vencidas()) {
            donde.append(" AND f.estado = 'PENDIENTE' AND f.fecha_vencimiento < :hoy");
        } else if (filtro.proximas()) {
            donde.append(" AND f.estado = 'PENDIENTE' AND f.fecha_vencimiento BETWEEN :hoy AND :limite");
            p.put("limite", hoy.plusDays(dias));
        }
        if (filtro.desde() != null) {
            donde.append(" AND f.fecha_vencimiento >= :desde");
            p.put("desde", filtro.desde());
        }
        if (filtro.hasta() != null) {
            donde.append(" AND f.fecha_vencimiento <= :hasta");
            p.put("hasta", filtro.hasta());
        }
        if (filtro.texto() != null && !filtro.texto().isBlank()) {
            String t = filtro.texto().strip();
            if (t.length() > 100) {
                throw ExcepcionNegocio.campoInvalido("q", "Texto de búsqueda demasiado largo.");
            }
            donde.append(" AND (f.numero ILIKE :q OR f.concepto ILIKE :q OR p.nombre ILIKE :q)");
            p.put("q", "%" + t.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        var cifras = jdbc.sql("""
                SELECT count(*), COALESCE(SUM(f.importe), 0),
                       COALESCE(SUM(f.importe) FILTER (WHERE f.estado = 'PENDIENTE'), 0),
                       COALESCE(SUM(f.importe) FILTER (WHERE f.estado = 'PENDIENTE' AND f.fecha_vencimiento < :hoy), 0)
                  FROM factura_recibida f JOIN proveedor p ON p.entidad_id = f.entidad_id AND p.id = f.proveedor_id"""
                + donde);
        p.forEach(cifras::param);
        Object[] totales = cifras.query((rs, n) -> new Object[] { rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3),
                rs.getBigDecimal(4) }).single();
        var datos = jdbc.sql(SELECT + donde
                + " ORDER BY f.fecha_vencimiento, lower(p.nombre), f.numero, f.id LIMIT :l OFFSET :o");
        p.forEach(datos::param);
        datos.param("l", TAMANO_PAGINA).param("o", (long) pagina * TAMANO_PAGINA);
        List<FacturaVista> elementos = datos.query((rs, n) -> fila(rs, hoy, dias).vista()).list();
        return new PaginaFacturas(elementos, pagina, TAMANO_PAGINA, (Long) totales[0], (BigDecimal) totales[1],
                (BigDecimal) totales[2], (BigDecimal) totales[3]);
    }

    @Transactional(readOnly = true)
    public FacturaDetalle detalle(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return leer(entidad, id);
    }

    private FacturaDetalle leer(UUID entidad, UUID id) {
        Fila f = buscar(entidad, id, false);
        FicheroInfo info = f.ficheroId() == null ? null : ficheros.buscar(POLITICA, f.ficheroId()).orElse(null);
        List<PagoFacturaVista> pagos = jdbc.sql("""
                SELECT pf.id, pf.fecha, pf.cuenta_id, c.nombre, pf.importe, pf.nota, pf.estado, pf.motivo, pf.deshecho,
                       (SELECT m.id FROM movimiento m WHERE m.entidad_id = pf.entidad_id AND m.origen = 'FACTURA'
                           AND m.pago_factura_id = pf.id) AS movimiento
                  FROM pago_factura pf JOIN cuenta_tesoreria c ON c.entidad_id = pf.entidad_id AND c.id = pf.cuenta_id
                 WHERE pf.entidad_id = :e AND pf.factura_id = :f
                 ORDER BY pf.estado DESC, pf.creado DESC""")
                .param("e", entidad).param("f", id)
                .query((rs, n) -> {
                    var deshecho = rs.getObject("deshecho", java.time.OffsetDateTime.class);
                    return new PagoFacturaVista(rs.getObject("id", UUID.class), rs.getObject("fecha", LocalDate.class),
                            rs.getObject("cuenta_id", UUID.class), rs.getString("nombre"), rs.getBigDecimal("importe"),
                            rs.getString("nota"), "VIGENTE".equals(rs.getString("estado")), rs.getString("motivo"),
                            deshecho == null ? null : deshecho.toInstant(), rs.getObject("movimiento", UUID.class));
                })
                .list();
        return new FacturaDetalle(f.vista(), f.nota(), info == null ? null : info.nombre(),
                info == null ? null : info.tipoMime(), info == null ? null : info.tamano(), f.motivoAnulacion(),
                f.anulada(), pagos);
    }

    private Fila buscar(UUID entidad, UUID id, boolean bloquear) {
        LocalDate hoy = EjerciciosContablesService.hoy();
        int dias = diasTarjeta(entidad);
        return jdbc.sql(SELECT + " WHERE f.entidad_id = :e AND f.id = :id" + (bloquear ? " FOR UPDATE OF f" : ""))
                .param("e", entidad).param("id", id).query((rs, n) -> fila(rs, hoy, dias)).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    @Transactional(readOnly = true)
    public ResumenVencimientos resumen() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        LocalDate hoy = EjerciciosContablesService.hoy();
        int dias = diasTarjeta(entidad);
        return jdbc.sql("""
                SELECT count(*) FILTER (WHERE fecha_vencimiento < :hoy),
                       COALESCE(SUM(importe) FILTER (WHERE fecha_vencimiento < :hoy), 0),
                       count(*) FILTER (WHERE fecha_vencimiento BETWEEN :hoy AND :limite),
                       COALESCE(SUM(importe) FILTER (WHERE fecha_vencimiento BETWEEN :hoy AND :limite), 0)
                  FROM factura_recibida WHERE entidad_id = :e AND estado = 'PENDIENTE'""")
                .param("e", entidad).param("hoy", hoy).param("limite", hoy.plusDays(dias))
                .query((rs, n) -> new ResumenVencimientos(rs.getLong(1), rs.getBigDecimal(2), rs.getLong(3),
                        rs.getBigDecimal(4), dias))
                .single();
    }

    // --- Configuración ----------------------------------------------------------------------------

    /** Días de aviso configurados (0 = sin correo). */
    int diasAviso(UUID entidad) {
        return jdbc.sql("SELECT aviso_facturas_dias FROM cuota_configuracion WHERE entidad_id = :e")
                .param("e", entidad).query(Integer.class).optional().orElse(AVISO_POR_DEFECTO);
    }

    /** Plazo de «vence pronto» en pantalla: el del aviso o, si el correo está apagado, el de por defecto. */
    private int diasTarjeta(UUID entidad) {
        int dias = diasAviso(entidad);
        return dias == 0 ? AVISO_POR_DEFECTO : dias;
    }

    @Transactional(readOnly = true)
    public ConfiguracionFacturas configuracion() {
        return new ConfiguracionFacturas(diasAviso(ContextoEntidad.entidadActivaObligatoria()));
    }

    @Transactional
    public ConfiguracionFacturas configurar(ConfiguracionFacturas datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        jdbc.sql("""
                INSERT INTO cuota_configuracion (entidad_id, aviso_facturas_dias, actualizado_por) VALUES (:e, :d, :u)
                ON CONFLICT (entidad_id) DO UPDATE SET aviso_facturas_dias = :d, actualizado = now(), actualizado_por = :u""")
                .param("e", entidad).param("d", datos.avisoDias()).param("u", usuario()).update();
        auditor.registrar("factura.configurar_aviso", "cuota_configuracion", entidad, Map.of("dias", datos.avisoDias()));
        return new ConfiguracionFacturas(datos.avisoDias());
    }

    // --- Alta y cambios ---------------------------------------------------------------------------

    @Transactional
    public FacturaDetalle crear(DatosFactura datos, MultipartFile fichero) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Validada v = validar(entidad, datos, null);
        UUID ficheroId = fichero == null || fichero.isEmpty() ? null : guardarFichero(fichero).id();
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("""
                    INSERT INTO factura_recibida (id, entidad_id, proveedor_id, numero, fecha_emision, fecha_vencimiento,
                           concepto, categoria_id, importe, nota, fichero_id, creado_por)
                    VALUES (:id, :e, :p, :n, :fe, :fv, :c, :cat, :i, :nota, :fich, :u)""")
                    .param("id", id).param("e", entidad).param("p", datos.proveedorId()).param("n", v.numero())
                    .param("fe", datos.fechaEmision()).param("fv", v.vencimiento()).param("c", datos.concepto().strip())
                    .param("cat", v.categoria()).param("i", datos.importe()).param("nota", ProveedoresService.limpia(datos.nota()))
                    .param("fich", ficheroId).param("u", usuario()).update();
        } catch (DuplicateKeyException e) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_REPETIDA);
        }
        auditor.registrar("factura.crear", "factura_recibida", id, Map.of("numero", v.numero(), "importe",
                datos.importe().toPlainString(), "vencimiento", v.vencimiento().toString(), "fichero", ficheroId != null));
        return leer(entidad, id);
    }

    @Transactional
    public FacturaDetalle modificar(UUID id, DatosFactura datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Fila antes = buscar(entidad, id, true);
        if (datos.version() == null) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO, "Falta la versión de la factura.");
        }
        comprobarVersion(antes, datos.version());
        FacturaVista a = antes.vista();
        if (a.estado() != EstadoFactura.PENDIENTE) {
            // Pagada o anulada: solo la nota.
            boolean cambiaAlgoMas = !a.proveedorId().equals(datos.proveedorId()) || !a.numero().equals(datos.numero().strip())
                    || !a.fechaEmision().equals(datos.fechaEmision())
                    || (datos.fechaVencimiento() != null && !a.fechaVencimiento().equals(datos.fechaVencimiento()))
                    || !a.concepto().equals(datos.concepto().strip())
                    || (datos.categoriaId() != null && !a.categoriaId().equals(datos.categoriaId()))
                    || a.importe().compareTo(datos.importe()) != 0;
            if (cambiaAlgoMas) {
                throw new ExcepcionNegocio(CodigoError.FACTURA_NO_PENDIENTE);
            }
            jdbc.sql("UPDATE factura_recibida SET nota = :n, version = version + 1 WHERE entidad_id = :e AND id = :id")
                    .param("n", ProveedoresService.limpia(datos.nota())).param("e", entidad).param("id", id).update();
            auditor.registrar("factura.modificar", "factura_recibida", id, Map.of("solo_nota", true));
            return leer(entidad, id);
        }
        Validada v = validar(entidad, datos, antes);
        boolean cambiaVencimiento = !v.vencimiento().equals(a.fechaVencimiento());
        try {
            jdbc.sql("""
                    UPDATE factura_recibida SET proveedor_id = :p, numero = :n, fecha_emision = :fe, fecha_vencimiento = :fv,
                           concepto = :c, categoria_id = :cat, importe = :i, nota = :nota, version = version + 1,
                           aviso_plazo = CASE WHEN :cv THEN NULL ELSE aviso_plazo END,
                           aviso_vencida = CASE WHEN :cv THEN NULL ELSE aviso_vencida END
                     WHERE entidad_id = :e AND id = :id""")
                    .param("p", datos.proveedorId()).param("n", v.numero()).param("fe", datos.fechaEmision())
                    .param("fv", v.vencimiento()).param("c", datos.concepto().strip()).param("cat", v.categoria())
                    .param("i", datos.importe()).param("nota", ProveedoresService.limpia(datos.nota()))
                    .param("cv", cambiaVencimiento).param("e", entidad).param("id", id).update();
        } catch (DuplicateKeyException e) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_REPETIDA);
        }
        auditor.registrar("factura.modificar", "factura_recibida", id, Map.of("numero", v.numero(), "importe",
                datos.importe().toPlainString(), "antes_importe", a.importe().toPlainString(), "vencimiento",
                v.vencimiento().toString()));
        return leer(entidad, id);
    }

    /**
     * Pone o sustituye el fichero de una factura pendiente; el anterior se borra al confirmar. El justificante de
     * una factura pagada no se sustituye (se deshace antes el pago): es la prueba del gasto apuntado en el libro.
     */
    @Transactional
    public FacturaDetalle cambiarFichero(UUID id, MultipartFile fichero) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Fila f = buscar(entidad, id, true);
        if (f.vista().estado() == EstadoFactura.ANULADA) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_ANULADA);
        }
        if (f.vista().estado() == EstadoFactura.PAGADA && f.ficheroId() != null) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_PAGADA_CON_FICHERO);
        }
        if (fichero == null || fichero.isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("fichero", "Elige el fichero de la factura.");
        }
        FicheroInfo nuevo = guardarFichero(fichero);
        jdbc.sql("UPDATE factura_recibida SET fichero_id = :f, version = version + 1 WHERE entidad_id = :e AND id = :id")
                .param("f", nuevo.id()).param("e", entidad).param("id", id).update();
        Map<String, Object> detalle = new java.util.HashMap<>(Map.of("sustituye", f.ficheroId() != null,
                "sha256", nuevo.sha256()));
        if (f.ficheroId() != null) {
            ficheros.buscar(POLITICA, f.ficheroId()).ifPresent(a -> detalle.put("sha256_anterior", a.sha256()));
            ficheros.borrar(POLITICA, f.ficheroId());
        }
        auditor.registrar("factura.fichero", "factura_recibida", id, detalle);
        return leer(entidad, id);
    }

    /** Abre el fichero de la factura; como mucho 60 descargas por minuto y persona, todas auditadas. */
    @Transactional
    public ContenidoFichero descargar(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Fila f = buscar(entidad, id, false);
        if (f.ficheroId() == null) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        if (auditor.contarRecientes(DESCARGAR, Duration.ofMinutes(1)) >= DESCARGAS_POR_MINUTO) {
            auditor.registrarDenegado(DESCARGAR, "factura_recibida", id, Map.of("motivo", "limite_por_minuto"));
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        auditor.registrar(DESCARGAR, "factura_recibida", id, Map.of());
        return ficheros.abrir(POLITICA, f.ficheroId());
    }

    @Transactional
    public FacturaDetalle anular(UUID id, String motivo, Long version) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Fila f = buscar(entidad, id, true);
        comprobarVersion(f, version);
        if (f.vista().estado() != EstadoFactura.PENDIENTE) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_NO_PENDIENTE);
        }
        jdbc.sql("""
                UPDATE factura_recibida SET estado = 'ANULADA', motivo_anulacion = :m, anulada = now(), anulada_por = :u,
                       version = version + 1 WHERE entidad_id = :e AND id = :id""")
                .param("m", motivo.strip()).param("u", usuario()).param("e", entidad).param("id", id).update();
        auditor.registrar("factura.anular", "factura_recibida", id, Map.of("motivo", motivo.strip()));
        return leer(entidad, id);
    }

    // --- Pago -------------------------------------------------------------------------------------

    @Transactional
    public FacturaDetalle pagar(UUID id, DatosPagoFactura datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Fila f = buscar(entidad, id, true);
        comprobarVersion(f, datos.version());
        FacturaVista factura = f.vista();
        if (factura.estado() != EstadoFactura.PENDIENTE) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_NO_PENDIENTE);
        }
        LocalDate hoy = EjerciciosContablesService.hoy();
        LocalDate fecha = datos.fecha() == null ? hoy : datos.fecha();
        if (fecha.isAfter(hoy)) {
            throw ExcepcionNegocio.campoInvalido("fecha", "La fecha de pago no puede ser futura.");
        }
        if (fecha.isBefore(factura.fechaEmision())) {
            throw ExcepcionNegocio.campoInvalido("fecha", "La fecha de pago no puede ser anterior a la de la factura.");
        }
        var cuenta = datos.cuentaId() == null ? cuentas.paraUso(entidad, UsoCuenta.BANCO)
                : cuentas.buscar(entidad, datos.cuentaId()).filter(c -> !c.archivada())
                        .orElseThrow(() -> new ExcepcionNegocio(CodigoError.CUENTA_NO_VALIDA));
        int ejercicio = ejercicios.exigirAbierto(entidad, fecha);
        if (ejercicio < cuenta.ejercicioApertura()) {
            throw ExcepcionNegocio.campoInvalido("fecha", "La cuenta empieza en el ejercicio "
                    + ejercicios.etiqueta(entidad, cuenta.ejercicioApertura()) + ": la fecha no puede ser anterior.");
        }
        UUID pago = UUID.randomUUID();
        try {
            jdbc.sql("""
                    INSERT INTO pago_factura (id, entidad_id, factura_id, fecha, cuenta_id, importe, nota, creado_por)
                    VALUES (:id, :e, :f, :fe, :c, :i, :n, :u)""")
                    .param("id", pago).param("e", entidad).param("f", id).param("fe", fecha).param("c", cuenta.id())
                    .param("i", factura.importe()).param("n", ProveedoresService.limpia(datos.nota()))
                    .param("u", usuario()).update();
        } catch (DuplicateKeyException e) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_NO_PENDIENTE);
        }
        jdbc.sql("UPDATE factura_recibida SET estado = 'PAGADA', version = version + 1 WHERE entidad_id = :e AND id = :id")
                .param("e", entidad).param("id", id).update();
        libro.apuntarPagoFactura(entidad, pago, ejercicio, fecha, cuenta.id(), factura.categoriaId(), factura.importe(),
                factura.numero(), factura.proveedor());
        auditor.registrar("factura.pagar", "factura_recibida", id, Map.of("pago", pago, "fecha", fecha.toString(),
                "importe", factura.importe().toPlainString(), "cuenta", cuenta.id()));
        return leer(entidad, id);
    }

    @Transactional
    public FacturaDetalle deshacerPago(UUID id, String motivo, Long version) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Fila f = buscar(entidad, id, true);
        comprobarVersion(f, version);
        if (f.vista().estado() != EstadoFactura.PAGADA) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_NO_PAGADA);
        }
        UUID pago = jdbc.sql("""
                SELECT id FROM pago_factura WHERE entidad_id = :e AND factura_id = :f AND estado = 'VIGENTE' FOR UPDATE""")
                .param("e", entidad).param("f", id).query(UUID.class).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.FACTURA_NO_PAGADA));
        String limpio = motivo.strip();
        jdbc.sql("""
                UPDATE pago_factura SET estado = 'DESHECHO', motivo = :m, deshecho = now(), deshecho_por = :u
                 WHERE entidad_id = :e AND id = :id""")
                .param("m", limpio).param("u", usuario()).param("e", entidad).param("id", pago).update();
        // Vuelve a pendiente y, si vence pronto o ya venció, se vuelve a avisar.
        jdbc.sql("""
                UPDATE factura_recibida SET estado = 'PENDIENTE', aviso_plazo = NULL, aviso_vencida = NULL,
                       version = version + 1 WHERE entidad_id = :e AND id = :id""")
                .param("e", entidad).param("id", id).update();
        libro.rectificarPagoFactura(entidad, pago, EjerciciosContablesService.hoy(), f.vista().numero(), limpio);
        auditor.registrar("factura.deshacer_pago", "factura_recibida", id, Map.of("pago", pago, "motivo", limpio));
        return leer(entidad, id);
    }

    // --- Utilidades -------------------------------------------------------------------------------

    private record Validada(String numero, LocalDate vencimiento, UUID categoria) {
    }

    private Validada validar(UUID entidad, DatosFactura d, Fila antes) {
        var proveedor = proveedores.buscar(entidad, d.proveedorId())
                .filter(p -> !p.archivado() || (antes != null && p.id().equals(antes.vista().proveedorId())))
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.PROVEEDOR_NO_VALIDO));
        LocalDate hoy = EjerciciosContablesService.hoy();
        if (d.fechaEmision().isAfter(hoy)) {
            throw ExcepcionNegocio.campoInvalido("fechaEmision", "La fecha de la factura no puede ser futura.");
        }
        LocalDate vencimiento = d.fechaVencimiento() == null ? d.fechaEmision() : d.fechaVencimiento();
        if (vencimiento.isBefore(d.fechaEmision())) {
            throw ExcepcionNegocio.campoInvalido("fechaVencimiento", "El vencimiento no puede ser anterior a la fecha de la factura.");
        }
        if (d.importe().scale() > 2 || d.importe().signum() <= 0) {
            throw ExcepcionNegocio.campoInvalido("importe", "El importe debe ser mayor que cero y con dos decimales como máximo.");
        }
        UUID categoriaId = d.categoriaId() != null ? d.categoriaId() : proveedor.categoriaId();
        if (categoriaId == null) {
            throw ExcepcionNegocio.campoInvalido("categoriaId", "Elige una categoría de gasto.");
        }
        UUID categoria = categorias.buscar(entidad, categoriaId)
                .filter(c -> c.tipo() == TipoMovimiento.GASTO
                        && (!c.archivada() || (antes != null && c.id().equals(antes.vista().categoriaId()))))
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.CATEGORIA_NO_VALIDA)).id();
        String numero = d.numero().strip();
        boolean repetida = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM factura_recibida WHERE entidad_id = :e AND proveedor_id = :p
                   AND lower(numero) = lower(:n) AND (CAST(:id AS UUID) IS NULL OR id <> :id))""")
                .param("e", entidad).param("p", d.proveedorId()).param("n", numero)
                .param("id", antes == null ? null : antes.vista().id()).query(Boolean.class).single();
        if (repetida) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_REPETIDA);
        }
        return new Validada(numero, vencimiento, categoria);
    }

    private static void comprobarVersion(Fila f, Long version) {
        if (version != null && !Objects.equals(version, f.vista().version())) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO,
                    "Otra persona ha cambiado esta factura. Recarga la página y vuelve a intentarlo.");
        }
    }

    private FicheroInfo guardarFichero(MultipartFile fichero) {
        try (InputStream contenido = fichero.getInputStream()) {
            return ficheros.guardar(POLITICA, fichero.getOriginalFilename(), contenido);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer la factura subida", e);
        }
    }

    private static UUID usuario() {
        return ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
    }
}

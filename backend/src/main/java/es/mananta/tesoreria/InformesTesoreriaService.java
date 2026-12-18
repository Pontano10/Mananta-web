package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.LimitadorPeticiones;
import es.mananta.entidad.api.EntidadDetalle;
import es.mananta.tesoreria.ExportadorInformes.Columna;
import es.mananta.tesoreria.ExportadorInformes.Fila;
import es.mananta.tesoreria.ExportadorInformes.Porcentaje;
import es.mananta.tesoreria.ExportadorInformes.Tabla;
import es.mananta.tesoreria.api.ColumnaComparativa;
import es.mananta.tesoreria.api.Comparativa;
import es.mananta.tesoreria.api.EstadoEjercicio;
import es.mananta.tesoreria.api.EstadoTesoreria;
import es.mananta.tesoreria.api.FilaComparativa;
import es.mananta.tesoreria.api.InformeResultados;
import es.mananta.tesoreria.api.LineaResultado;
import es.mananta.tesoreria.api.MesResultado;
import es.mananta.tesoreria.api.MovimientoVista;
import es.mananta.tesoreria.api.SaldoInforme;
import es.mananta.tesoreria.api.TipoCuentaTesoreria;

/**
 * Informes de tesorería (S35): cuenta de ingresos y gastos, estado de tesorería y comparativa entre ejercicios, y su
 * descarga en Excel y PDF (también la del libro). Son de solo lectura: no guardan ni recalculan nada. Usan la misma
 * fórmula que el libro y el cierre (criterio de caja: la fecha del movimiento; las rectificaciones restan en su
 * categoría; los traspasos no cuentan), así que cuadran al céntimo con ellos.
 */
@Service
public class InformesTesoreriaService {

    static final int MAX_EJERCICIOS = 5;
    static final int DESCARGAS_POR_MINUTO = 10;
    static final int MAX_FILAS_LIBRO = 20_000;
    private static final BigDecimal CIEN = BigDecimal.valueOf(100);

    /** Un fichero para descargar. */
    public record Descarga(byte[] contenido, String nombre) {
    }

    private final JdbcClient jdbc;
    private final EjerciciosContablesService ejercicios;
    private final CuentasTesoreriaService cuentas;
    private final LibroService libro;
    private final ReciboPdfService membretes;
    private final LimitadorPeticiones limitador;
    private final Auditor auditor;

    InformesTesoreriaService(JdbcClient jdbc, EjerciciosContablesService ejercicios, CuentasTesoreriaService cuentas,
            LibroService libro, ReciboPdfService membretes, LimitadorPeticiones limitador, Auditor auditor) {
        this.jdbc = jdbc;
        this.ejercicios = ejercicios;
        this.cuentas = cuentas;
        this.libro = libro;
        this.membretes = membretes;
        this.limitador = limitador;
        this.auditor = auditor;
    }

    /** El ejercicio pedido (o el actual) si existe; {@code 404 ejercicio_no_encontrado} si no. */
    private EjerciciosContablesService.Ejercicio ejercicio(UUID entidad, Integer numero) {
        int n = numero == null ? ejercicios.actual(entidad) : numero;
        return ejercicios.buscar(entidad, n).orElseThrow(() -> new ExcepcionNegocio(CodigoError.EJERCICIO_NO_ENCONTRADO));
    }

    private static boolean provisional(EjerciciosContablesService.Ejercicio e) {
        return e.estado() != EstadoEjercicio.CERRADO;
    }

    // --- Cuenta de ingresos y gastos --------------------------------------------------------------

    @Transactional
    public InformeResultados resultados(Integer numero, UUID cuentaId) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        EjerciciosContablesService.Ejercicio e = ejercicio(entidad, numero);
        String cuentaNombre = null;
        if (cuentaId != null) {
            cuentaNombre = cuentas.buscar(entidad, cuentaId).map(CuentasTesoreriaService.Cuenta::nombre)
                    .orElseThrow(() -> new ExcepcionNegocio(CodigoError.CUENTA_NO_VALIDA));
        }
        Optional<EjerciciosContablesService.Ejercicio> anterior = ejercicios.buscar(entidad, e.numero() - 1);
        boolean hayAnterior = anterior.isPresent();
        record Bruta(UUID id, String tipo, String nombre, String pgc, boolean archivada, BigDecimal actual,
                BigDecimal previo) {
        }
        List<Bruta> brutas = jdbc.sql("""
                SELECT cat.id, cat.tipo, cat.nombre, cat.codigo_pgc, cat.archivada,
                       COALESCE(SUM(m.importe) FILTER (WHERE m.ejercicio = :n), 0) AS actual,
                       COALESCE(SUM(m.importe) FILTER (WHERE m.ejercicio = :a), 0) AS previo,
                       count(m.id) AS usados
                  FROM categoria_movimiento cat
                  LEFT JOIN movimiento m ON m.entidad_id = cat.entidad_id AND m.categoria_id = cat.id
                       AND m.ejercicio IN (:n, :a) AND m.tipo IN ('INGRESO', 'GASTO')
                       AND (CAST(:c AS uuid) IS NULL OR m.cuenta_id = CAST(:c AS uuid))
                 WHERE cat.entidad_id = :e
                 GROUP BY cat.id, cat.tipo, cat.nombre, cat.codigo_pgc, cat.archivada, cat.orden
                HAVING NOT cat.archivada OR count(m.id) > 0
                 ORDER BY cat.orden, lower(cat.nombre), cat.id""")
                .param("e", entidad).param("n", e.numero()).param("a", e.numero() - 1).param("c", cuentaId)
                .query((rs, i) -> new Bruta(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getBoolean(5), rs.getBigDecimal(6), rs.getBigDecimal(7)))
                .list();
        BigDecimal[] totales = { BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO };
        for (Bruta b : brutas) {
            int base = "INGRESO".equals(b.tipo()) ? 0 : 1;
            totales[base] = totales[base].add(b.actual());
            totales[base + 2] = totales[base + 2].add(b.previo());
        }
        List<LineaResultado> ingresos = new ArrayList<>();
        List<LineaResultado> gastos = new ArrayList<>();
        for (Bruta b : brutas) {
            boolean ingreso = "INGRESO".equals(b.tipo());
            BigDecimal total = ingreso ? totales[0] : totales[1];
            BigDecimal previo = hayAnterior ? b.previo() : null;
            BigDecimal diferencia = previo == null ? null : b.actual().subtract(previo);
            LineaResultado linea = new LineaResultado(b.id(), b.nombre(), b.pgc(), b.archivada(), b.actual(),
                    porcentaje(b.actual(), total), previo, diferencia, porcentaje(diferencia, previo));
            (ingreso ? ingresos : gastos).add(linea);
        }
        BigDecimal ingresosAnterior = hayAnterior ? totales[2] : null;
        BigDecimal gastosAnterior = hayAnterior ? totales[3] : null;
        return new InformeResultados(e.numero(), e.etiqueta(), e.inicio(), e.fin(), provisional(e),
                hayAnterior ? e.numero() - 1 : null, anterior.map(EjerciciosContablesService.Ejercicio::etiqueta).orElse(null),
                cuentaId, cuentaNombre, ingresos, gastos, totales[0], totales[1], totales[0].subtract(totales[1]),
                ingresosAnterior, gastosAnterior, hayAnterior ? ingresosAnterior.subtract(gastosAnterior) : null,
                meses(entidad, e, cuentaId));
    }

    /** Parte de {@code valor} sobre {@code total} en %, con un decimal; nula si el total es cero o falta. */
    static BigDecimal porcentaje(BigDecimal valor, BigDecimal total) {
        if (valor == null || total == null || total.signum() == 0) {
            return null;
        }
        return valor.multiply(CIEN).divide(total.abs(), 1, RoundingMode.HALF_UP);
    }

    private List<MesResultado> meses(UUID entidad, EjerciciosContablesService.Ejercicio e, UUID cuentaId) {
        record Dia(LocalDate fecha, BigDecimal ingresos, BigDecimal gastos) {
        }
        List<Dia> dias = jdbc.sql("""
                SELECT fecha, COALESCE(SUM(importe) FILTER (WHERE tipo = 'INGRESO'), 0),
                       COALESCE(SUM(importe) FILTER (WHERE tipo = 'GASTO'), 0)
                  FROM movimiento WHERE entidad_id = :e AND ejercicio = :n AND tipo IN ('INGRESO', 'GASTO')
                   AND (CAST(:c AS uuid) IS NULL OR cuenta_id = CAST(:c AS uuid))
                 GROUP BY fecha""")
                .param("e", entidad).param("n", e.numero()).param("c", cuentaId)
                .query((rs, i) -> new Dia(rs.getObject(1, LocalDate.class), rs.getBigDecimal(2), rs.getBigDecimal(3)))
                .list();
        List<MesResultado> meses = new ArrayList<>();
        BigDecimal acumulado = BigDecimal.ZERO;
        for (LocalDate desde = e.inicio(); !desde.isAfter(e.fin()); desde = desde.plusMonths(1).withDayOfMonth(1)) {
            LocalDate finMes = desde.withDayOfMonth(desde.lengthOfMonth());
            LocalDate hasta = finMes.isAfter(e.fin()) ? e.fin() : finMes;
            BigDecimal ingresos = BigDecimal.ZERO;
            BigDecimal gastos = BigDecimal.ZERO;
            for (Dia d : dias) {
                if (!d.fecha().isBefore(desde) && !d.fecha().isAfter(hasta)) {
                    ingresos = ingresos.add(d.ingresos());
                    gastos = gastos.add(d.gastos());
                }
            }
            BigDecimal resultado = ingresos.subtract(gastos);
            acumulado = acumulado.add(resultado);
            meses.add(new MesResultado(desde.getYear(), desde.getMonthValue(), desde, hasta, ingresos, gastos, resultado,
                    acumulado));
        }
        return meses;
    }

    // --- Estado de tesorería ----------------------------------------------------------------------

    @Transactional
    public EstadoTesoreria estado(Integer numero) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        EjerciciosContablesService.Ejercicio e = ejercicio(entidad, numero);
        List<SaldoInforme> saldos = saldos(entidad, e.numero());
        BigDecimal[] suma = new BigDecimal[6];
        java.util.Arrays.fill(suma, BigDecimal.ZERO);
        for (SaldoInforme s : saldos) {
            suma[0] = suma[0].add(s.inicial());
            suma[1] = suma[1].add(s.ingresos());
            suma[2] = suma[2].add(s.gastos());
            suma[3] = suma[3].add(s.traspasosEntrada());
            suma[4] = suma[4].add(s.traspasosSalida());
            suma[5] = suma[5].add(s.saldoFinal());
        }
        SaldoInforme total = new SaldoInforme(null, null, null, false, suma[0], suma[1], suma[2], suma[3], suma[4],
                suma[5]);
        LocalDate hoy = EjerciciosContablesService.hoy();
        Object[] cobro = jdbc.sql("""
                SELECT count(*), COALESCE(SUM(importe - importe_cobrado), 0),
                       COALESCE(SUM(importe - importe_cobrado) FILTER (WHERE estado = 'DEVUELTO'), 0),
                       COALESCE(SUM(importe - importe_cobrado) FILTER (WHERE fecha_inicio <= :hoy), 0)
                  FROM recibo WHERE entidad_id = :e AND ejercicio <= :n AND estado IN ('PENDIENTE', 'PARCIAL', 'DEVUELTO')""")
                .param("e", entidad).param("n", e.numero()).param("hoy", hoy)
                .query((rs, i) -> new Object[] { rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3),
                        rs.getBigDecimal(4) })
                .single();
        Object[] pago = jdbc.sql("""
                SELECT count(*), COALESCE(SUM(importe), 0),
                       COALESCE(SUM(importe) FILTER (WHERE fecha_vencimiento < :hoy), 0)
                  FROM factura_recibida WHERE entidad_id = :e AND estado = 'PENDIENTE' AND fecha_emision <= :fin""")
                .param("e", entidad).param("fin", e.fin()).param("hoy", hoy)
                .query((rs, i) -> new Object[] { rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3) })
                .single();
        BigDecimal pendienteCobro = (BigDecimal) cobro[1];
        BigDecimal pendientePago = (BigDecimal) pago[1];
        return new EstadoTesoreria(e.numero(), e.etiqueta(), e.inicio(), e.fin(), provisional(e), saldos, total,
                (Long) cobro[0], pendienteCobro, (BigDecimal) cobro[2], (BigDecimal) cobro[3], (Long) pago[0],
                pendientePago, (BigDecimal) pago[2], total.saldoFinal().add(pendienteCobro).subtract(pendientePago), hoy);
    }

    /**
     * Saldos por cuenta con el desglose del ejercicio. Misma fórmula que {@link EjerciciosContablesService#saldos}:
     * inicial = apertura + todo lo movido en ejercicios anteriores desde el de apertura.
     */
    private List<SaldoInforme> saldos(UUID entidad, int numero) {
        return jdbc.sql("""
                SELECT c.id, c.nombre, c.tipo, c.archivada, c.saldo_apertura,
                       COALESCE(SUM(CASE WHEN m.ejercicio < :n THEN
                           CASE WHEN m.cuenta_destino_id = c.id OR m.tipo = 'INGRESO' THEN m.importe ELSE -m.importe END
                       END), 0) AS previo,
                       COALESCE(SUM(m.importe) FILTER (WHERE m.ejercicio = :n AND m.tipo = 'INGRESO'), 0) AS ingresos,
                       COALESCE(SUM(m.importe) FILTER (WHERE m.ejercicio = :n AND m.tipo = 'GASTO'), 0) AS gastos,
                       COALESCE(SUM(m.importe) FILTER (WHERE m.ejercicio = :n AND m.tipo = 'TRASPASO'
                           AND m.cuenta_destino_id = c.id), 0) AS entra,
                       COALESCE(SUM(m.importe) FILTER (WHERE m.ejercicio = :n AND m.tipo = 'TRASPASO'
                           AND m.cuenta_id = c.id), 0) AS sale
                  FROM cuenta_tesoreria c
                  LEFT JOIN movimiento m ON m.entidad_id = c.entidad_id AND (m.cuenta_id = c.id OR m.cuenta_destino_id = c.id)
                       AND m.ejercicio >= c.ejercicio_apertura AND m.ejercicio <= :n
                 WHERE c.entidad_id = :e AND c.ejercicio_apertura <= :n
                 GROUP BY c.id, c.nombre, c.tipo, c.archivada, c.saldo_apertura, c.orden
                 ORDER BY c.archivada, c.orden, lower(c.nombre)""")
                .param("e", entidad).param("n", numero)
                .query((rs, i) -> {
                    BigDecimal inicial = rs.getBigDecimal("saldo_apertura").add(rs.getBigDecimal("previo"));
                    BigDecimal ingresos = rs.getBigDecimal("ingresos");
                    BigDecimal gastos = rs.getBigDecimal("gastos");
                    BigDecimal entra = rs.getBigDecimal("entra");
                    BigDecimal sale = rs.getBigDecimal("sale");
                    return new SaldoInforme(rs.getObject("id", UUID.class), rs.getString("nombre"),
                            TipoCuentaTesoreria.valueOf(rs.getString("tipo")), rs.getBoolean("archivada"), inicial,
                            ingresos, gastos, entra, sale, inicial.add(ingresos).subtract(gastos).add(entra).subtract(sale));
                }).list();
    }

    // --- Comparativa ------------------------------------------------------------------------------

    @Transactional
    public Comparativa comparativa(Integer desde, Integer hasta) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        int h = hasta == null ? ejercicios.actual(entidad) : hasta;
        int d = desde == null ? h - 2 : desde;
        if (d > h) {
            throw ExcepcionNegocio.campoInvalido("desde", "El primer ejercicio no puede ser posterior al último.");
        }
        if (h - d + 1 > MAX_EJERCICIOS) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADOS_EJERCICIOS);
        }
        List<EjerciciosContablesService.Ejercicio> lista = new ArrayList<>();
        for (int n = d; n <= h; n++) {
            ejercicios.buscar(entidad, n).ifPresent(lista::add);
        }
        if (lista.isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.EJERCICIO_NO_ENCONTRADO);
        }
        List<Integer> numeros = lista.stream().map(EjerciciosContablesService.Ejercicio::numero).toList();
        List<ColumnaComparativa> columnas = new ArrayList<>();
        for (EjerciciosContablesService.Ejercicio e : lista) {
            BigDecimal[] t = ejercicios.totales(entidad, e.numero());
            BigDecimal saldo = saldos(entidad, e.numero()).stream().map(SaldoInforme::saldoFinal)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            long hermanos = jdbc.sql("""
                    SELECT count(DISTINCT hermano_id) FROM recibo WHERE entidad_id = :e AND ejercicio = :n
                       AND estado <> 'ANULADO' AND tipo IN ('ORDINARIA', 'EXTRAORDINARIA')""")
                    .param("e", entidad).param("n", e.numero()).query(Long.class).single();
            columnas.add(new ColumnaComparativa(e.numero(), e.etiqueta(), provisional(e), t[0], t[1], t[0].subtract(t[1]),
                    saldo, hermanos));
        }
        record Celda(UUID id, String tipo, String nombre, String pgc, int ejercicio, BigDecimal importe) {
        }
        List<Celda> celdas = jdbc.sql("""
                SELECT cat.id, cat.tipo, cat.nombre, cat.codigo_pgc, m.ejercicio, COALESCE(SUM(m.importe), 0)
                  FROM categoria_movimiento cat
                  LEFT JOIN movimiento m ON m.entidad_id = cat.entidad_id AND m.categoria_id = cat.id
                       AND m.ejercicio IN (:ns) AND m.tipo IN ('INGRESO', 'GASTO')
                 WHERE cat.entidad_id = :e AND (NOT cat.archivada OR m.id IS NOT NULL)
                 GROUP BY cat.id, cat.tipo, cat.nombre, cat.codigo_pgc, cat.orden, m.ejercicio
                 ORDER BY cat.orden, lower(cat.nombre), cat.id""")
                .param("e", entidad).param("ns", numeros)
                .query((rs, i) -> new Celda(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getObject(5) == null ? 0 : rs.getInt(5), rs.getBigDecimal(6)))
                .list();
        Map<UUID, Celda> categorias = new LinkedHashMap<>();
        Map<UUID, Map<Integer, BigDecimal>> importes = new LinkedHashMap<>();
        for (Celda c : celdas) {
            categorias.putIfAbsent(c.id(), c);
            importes.computeIfAbsent(c.id(), k -> new LinkedHashMap<>()).merge(c.ejercicio(), c.importe(), BigDecimal::add);
        }
        List<FilaComparativa> ingresos = new ArrayList<>();
        List<FilaComparativa> gastos = new ArrayList<>();
        for (Celda c : categorias.values()) {
            Map<Integer, BigDecimal> porEjercicio = importes.get(c.id());
            List<BigDecimal> fila = numeros.stream().map(n -> porEjercicio.getOrDefault(n, BigDecimal.ZERO)).toList();
            FilaComparativa f = new FilaComparativa(c.id(), c.nombre(), c.pgc(), fila);
            ("INGRESO".equals(c.tipo()) ? ingresos : gastos).add(f);
        }
        return new Comparativa(columnas, ingresos, gastos);
    }

    // --- Descargas --------------------------------------------------------------------------------

    /** Formato de descarga. */
    public enum Formato {
        EXCEL("xlsx"), PDF("pdf");

        final String extension;

        Formato(String extension) {
            this.extension = extension;
        }
    }

    /** Comprueba el límite de descargas de informes (10 por minuto y usuario, compartido por todos). */
    void limitar() {
        UUID usuario = ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
        if (!limitador.permitir("informe-tesoreria:" + usuario, DESCARGAS_POR_MINUTO)) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
    }

    /** Excel o PDF de las tablas con el membrete de la entidad, auditado. */
    Descarga descargar(Formato formato, String informe, Object ejercicio, String titulo, String detalle, boolean provisional,
            List<Tabla> tablas, boolean apaisado, String nombre) {
        byte[] contenido;
        if (formato == Formato.EXCEL) {
            contenido = ExportadorInformes.excel(tablas);
        } else {
            EntidadDetalle entidad = membretes.entidad();
            contenido = ExportadorInformes.pdf(entidad.datos().nombre(), membretes.logo(entidad), titulo, detalle,
                    provisional ? TextosTesoreria.texto("informe.provisional") : null, tablas, apaisado);
        }
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("informe", informe);
        datos.put("formato", formato.name());
        if (ejercicio != null) {
            datos.put("ejercicio", ejercicio.toString());
        }
        auditor.registrar("informe_tesoreria.exportar", "informe", null, datos);
        return new Descarga(contenido, nombre + "." + formato.extension);
    }

    private static String generado() {
        return TextosTesoreria.texto("informe.generado", TextosTesoreria.fecha(EjerciciosContablesService.hoy()));
    }

    private static Columna texto(String clave, float peso) {
        return new Columna(TextosTesoreria.texto(clave), peso, false);
    }

    private static Columna numero(String titulo) {
        return new Columna(titulo, 1.4f, true);
    }

    private static Columna numeroClave(String clave) {
        return numero(TextosTesoreria.texto(clave));
    }

    @Transactional
    public Descarga resultadosDescarga(Integer numero, UUID cuentaId, boolean meses, Formato formato) {
        limitar();
        InformeResultados r = resultados(numero, cuentaId);
        boolean conAnterior = r.anterior() != null;
        List<Columna> columnas = new ArrayList<>(List.of(texto("informe.col.categoria", 4f), texto("informe.col.pgc", 1f),
                numeroClave("informe.col.importe"), numeroClave("informe.col.porcentaje")));
        if (conAnterior) {
            columnas.add(numero(TextosTesoreria.texto("informe.col.ejercicio", r.etiquetaAnterior())));
            columnas.add(numeroClave("informe.col.diferencia"));
            columnas.add(numeroClave("informe.col.variacion"));
        }
        List<Tabla> tablas = new ArrayList<>();
        tablas.add(tablaLineas(TextosTesoreria.texto("informe.ingresos"), columnas, r.ingresos(), r.totalIngresos(),
                r.ingresosAnterior(), conAnterior));
        tablas.add(tablaLineas(TextosTesoreria.texto("informe.gastos"), columnas, r.gastos(), r.totalGastos(),
                r.gastosAnterior(), conAnterior));
        List<Columna> colResumen = new ArrayList<>(List.of(texto("informe.col.concepto", 5f),
                numeroClave("informe.col.importe")));
        if (conAnterior) {
            colResumen.add(numero(TextosTesoreria.texto("informe.col.ejercicio", r.etiquetaAnterior())));
        }
        List<Fila> resumen = new ArrayList<>();
        resumen.add(filaResumen("informe.total.ingresos", r.totalIngresos(), r.ingresosAnterior(), conAnterior, false));
        resumen.add(filaResumen("informe.total.gastos", r.totalGastos(), r.gastosAnterior(), conAnterior, false));
        resumen.add(filaResumen("informe.resultado", r.resultado(), r.resultadoAnterior(), conAnterior, true));
        tablas.add(new Tabla(TextosTesoreria.texto("informe.resumen"), TextosTesoreria.texto("informe.resumen"),
                colResumen, resumen, null));
        if (meses || formato == Formato.EXCEL) {
            List<Fila> filas = new ArrayList<>();
            for (MesResultado m : r.meses()) {
                filas.add(Fila.de(TextosTesoreria.texto("informe.mes." + m.mes()) + " " + m.anio(), m.ingresos(),
                        m.gastos(), m.resultado(), m.acumulado()));
            }
            filas.add(Fila.total(TextosTesoreria.texto("informe.total"), r.totalIngresos(), r.totalGastos(), r.resultado(),
                    null));
            tablas.add(new Tabla(TextosTesoreria.texto("informe.meses"), TextosTesoreria.texto("informe.meses"),
                    List.of(texto("informe.col.mes", 3f), numeroClave("informe.col.ingresos"),
                            numeroClave("informe.col.gastos"), numeroClave("informe.col.resultado"),
                            numeroClave("informe.col.acumulado")),
                    filas, null));
        }
        String detalle = TextosTesoreria.texto("informe.detalle", r.etiqueta(), TextosTesoreria.fecha(r.inicio()),
                TextosTesoreria.fecha(r.fin()))
                + (r.cuentaNombre() == null ? "" : " · " + TextosTesoreria.texto("informe.detalle.cuenta", r.cuentaNombre()))
                + " · " + generado();
        return descargar(formato, "resultados", r.ejercicio(), TextosTesoreria.texto("informe.resultados.titulo"), detalle,
                r.provisional(), tablas, conAnterior, TextosTesoreria.texto("informe.resultados.nombre", r.etiqueta()
                        .replace('/', '-')));
    }

    private static Tabla tablaLineas(String titulo, List<Columna> columnas, List<LineaResultado> lineas, BigDecimal total,
            BigDecimal totalAnterior, boolean conAnterior) {
        List<Fila> filas = new ArrayList<>();
        for (LineaResultado l : lineas) {
            List<Object> v = new ArrayList<>(List.of(l.nombre(), l.codigoPgc() == null ? "" : l.codigoPgc(), l.importe(),
                    new Porcentaje(l.porcentaje())));
            if (conAnterior) {
                v.add(l.anterior());
                v.add(l.diferencia());
                v.add(new Porcentaje(l.variacion()));
            }
            filas.add(new Fila(v, false));
        }
        List<Object> t = new ArrayList<>(List.of(TextosTesoreria.texto("informe.total"), "", total,
                new Porcentaje(total.signum() == 0 ? null : CIEN.setScale(1))));
        if (conAnterior) {
            BigDecimal dif = total.subtract(totalAnterior);
            t.add(totalAnterior);
            t.add(dif);
            t.add(new Porcentaje(porcentaje(dif, totalAnterior)));
        }
        filas.add(new Fila(t, true));
        return new Tabla(titulo, titulo, columnas, filas, TextosTesoreria.texto("informe.vacio"));
    }

    private static Fila filaResumen(String clave, BigDecimal importe, BigDecimal anterior, boolean conAnterior,
            boolean total) {
        List<Object> v = new ArrayList<>(List.of(TextosTesoreria.texto(clave), importe));
        if (conAnterior) {
            v.add(anterior);
        }
        return new Fila(v, total);
    }

    @Transactional
    public Descarga estadoDescarga(Integer numero, Formato formato) {
        limitar();
        EstadoTesoreria s = estado(numero);
        List<Fila> filas = new ArrayList<>();
        for (SaldoInforme c : s.cuentas()) {
            filas.add(filaSaldo(c.nombre() + (c.archivada() ? " " + TextosTesoreria.texto("informe.archivada") : ""), c,
                    false));
        }
        filas.add(filaSaldo(TextosTesoreria.texto("informe.total"), s.total(), true));
        List<Tabla> tablas = new ArrayList<>();
        tablas.add(new Tabla(TextosTesoreria.texto("informe.saldos"), TextosTesoreria.texto("informe.saldos"),
                List.of(texto("informe.col.cuenta", 3f), numeroClave("informe.col.inicial"),
                        numeroClave("informe.col.ingresos"), numeroClave("informe.col.gastos"),
                        numeroClave("informe.col.traspasosEntrada"), numeroClave("informe.col.traspasosSalida"),
                        numeroClave(s.provisional() ? "informe.col.saldoActual" : "informe.col.saldoFinal")),
                filas, TextosTesoreria.texto("informe.vacio")));
        List<Fila> pendiente = List.of(
                Fila.de(TextosTesoreria.texto("informe.saldoTotal"), s.total().saldoFinal()),
                Fila.de(TextosTesoreria.texto("informe.pendienteCobro", s.recibosPendientes()), s.pendienteCobro()),
                Fila.de(TextosTesoreria.texto("informe.devuelto"), s.devuelto()),
                Fila.de(TextosTesoreria.texto("informe.vencidoCobro"), s.vencidoCobro()),
                Fila.de(TextosTesoreria.texto("informe.pendientePago", s.facturasPendientes()), s.pendientePago()),
                Fila.de(TextosTesoreria.texto("informe.vencidoPago"), s.vencidoPago()),
                Fila.total(TextosTesoreria.texto("informe.posicionNeta"), s.posicionNeta()));
        tablas.add(new Tabla(TextosTesoreria.texto("informe.pendiente", TextosTesoreria.fecha(s.fecha())),
                TextosTesoreria.texto("informe.pendiente.hoja"),
                List.of(texto("informe.col.concepto", 5f), numeroClave("informe.col.importe")), pendiente, null));
        String detalle = TextosTesoreria.texto("informe.detalle", s.etiqueta(), TextosTesoreria.fecha(s.inicio()),
                TextosTesoreria.fecha(s.fin())) + " · " + generado();
        return descargar(formato, "estado", s.ejercicio(), TextosTesoreria.texto("informe.estado.titulo"), detalle,
                s.provisional(), tablas, true, TextosTesoreria.texto("informe.estado.nombre", s.etiqueta().replace('/', '-')));
    }

    private static Fila filaSaldo(String nombre, SaldoInforme c, boolean total) {
        return new Fila(java.util.Arrays.asList(nombre, c.inicial(), c.ingresos(), c.gastos(), c.traspasosEntrada(),
                c.traspasosSalida(), c.saldoFinal()), total);
    }

    @Transactional
    public Descarga comparativaDescarga(Integer desde, Integer hasta, Formato formato) {
        limitar();
        Comparativa c = comparativa(desde, hasta);
        List<Columna> columnas = new ArrayList<>(List.of(texto("informe.col.categoria", 4f)));
        boolean algunaProvisional = false;
        for (ColumnaComparativa e : c.ejercicios()) {
            columnas.add(numero(e.etiqueta() + (e.provisional() ? " *" : "")));
            algunaProvisional |= e.provisional();
        }
        List<Tabla> tablas = new ArrayList<>();
        tablas.add(tablaComparativa(TextosTesoreria.texto("informe.ingresos"), columnas, c.ingresos(),
                c.ejercicios().stream().map(ColumnaComparativa::ingresos).toList()));
        tablas.add(tablaComparativa(TextosTesoreria.texto("informe.gastos"), columnas, c.gastos(),
                c.ejercicios().stream().map(ColumnaComparativa::gastos).toList()));
        List<Fila> resumen = new ArrayList<>();
        resumen.add(filaPorEjercicio("informe.total.ingresos", c.ejercicios().stream().map(ColumnaComparativa::ingresos)
                .toList(), false));
        resumen.add(filaPorEjercicio("informe.total.gastos", c.ejercicios().stream().map(ColumnaComparativa::gastos)
                .toList(), false));
        resumen.add(filaPorEjercicio("informe.resultado", c.ejercicios().stream().map(ColumnaComparativa::resultado)
                .toList(), true));
        resumen.add(filaPorEjercicio("informe.saldoFinal", c.ejercicios().stream().map(ColumnaComparativa::saldoFinal)
                .toList(), false));
        resumen.add(filaPorEjercicio("informe.hermanos", c.ejercicios().stream()
                .map(e -> (Object) e.hermanosConRecibos()).toList(), false));
        tablas.add(new Tabla(TextosTesoreria.texto("informe.resumen"), TextosTesoreria.texto("informe.resumen"),
                columnas, resumen, null));
        ColumnaComparativa primero = c.ejercicios().getFirst();
        ColumnaComparativa ultimo = c.ejercicios().getLast();
        String detalle = TextosTesoreria.texto("informe.comparativa.detalle", primero.etiqueta(), ultimo.etiqueta())
                + (algunaProvisional ? " · " + TextosTesoreria.texto("informe.comparativa.provisional") : "") + " · "
                + generado();
        return descargar(formato, "comparativa", primero.ejercicio() + "-" + ultimo.ejercicio(),
                TextosTesoreria.texto("informe.comparativa.titulo"), detalle, false, tablas, c.ejercicios().size() > 3,
                TextosTesoreria.texto("informe.comparativa.nombre", primero.etiqueta().replace('/', '-'),
                        ultimo.etiqueta().replace('/', '-')));
    }

    private static Tabla tablaComparativa(String titulo, List<Columna> columnas, List<FilaComparativa> filas,
            List<BigDecimal> totales) {
        List<Fila> resultado = new ArrayList<>();
        for (FilaComparativa f : filas) {
            List<Object> v = new ArrayList<>();
            v.add(f.nombre());
            v.addAll(f.importes());
            resultado.add(new Fila(v, false));
        }
        List<Object> t = new ArrayList<>();
        t.add(TextosTesoreria.texto("informe.total"));
        t.addAll(totales);
        resultado.add(new Fila(t, true));
        return new Tabla(titulo, titulo, columnas, resultado, TextosTesoreria.texto("informe.vacio"));
    }

    private static Fila filaPorEjercicio(String clave, List<?> valores, boolean total) {
        List<Object> v = new ArrayList<>();
        v.add(TextosTesoreria.texto(clave));
        v.addAll(valores);
        return new Fila(v, total);
    }

    /** El libro con los filtros dados en Excel (hasta 20.000 movimientos), del más antiguo al más reciente. */
    @Transactional
    public Descarga libroExcel(LibroService.Filtro filtro) {
        limitar();
        List<MovimientoVista> movimientos = libro.paraExportar(filtro, MAX_FILAS_LIBRO);
        List<Fila> filas = new ArrayList<>();
        for (MovimientoVista m : movimientos) {
            String cuenta = m.cuentaDestino() == null ? m.cuenta() : m.cuenta() + " → " + m.cuentaDestino();
            filas.add(Fila.de(m.fecha(), TextosTesoreria.texto("informe.tipo." + m.tipo().name()), cuenta,
                    m.categoria() == null ? "" : m.categoria(), m.concepto(),
                    m.tipo() == es.mananta.tesoreria.api.TipoMovimiento.GASTO ? m.importe().negate() : m.importe(),
                    TextosTesoreria.texto("informe.origen." + m.origen().name()), m.nota() == null ? "" : m.nota()));
        }
        Tabla tabla = new Tabla(null, TextosTesoreria.texto("informe.libro.hoja"),
                List.of(texto("informe.col.fecha", 2f), texto("informe.col.tipo", 2f), texto("informe.col.cuenta", 4f),
                        texto("informe.col.categoria", 4f), texto("informe.col.concepto", 7f),
                        numeroClave("informe.col.importe"), texto("informe.col.origen", 3f),
                        texto("informe.col.nota", 6f)),
                filas, null);
        Integer ejercicio = filtro.ejercicio();
        Descarga d = descargar(Formato.EXCEL, "libro", ejercicio, null, null, false, List.of(tabla), false,
                TextosTesoreria.texto("informe.libro.nombre",
                        ejercicio == null ? TextosTesoreria.texto("informe.libro.actual") : String.valueOf(ejercicio)));
        return d;
    }
}

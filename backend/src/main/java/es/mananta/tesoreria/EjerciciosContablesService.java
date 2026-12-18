package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
import es.mananta.entidad.EntidadService;
import es.mananta.tesoreria.api.EjercicioVista;
import es.mananta.tesoreria.api.EstadoEjercicio;
import es.mananta.tesoreria.api.SaldoCuenta;

/**
 * Ejercicios contables del libro (S33). Cada ejercicio se crea al usarse por primera vez con las fechas del inicio
 * de ejercicio que tenga entonces la entidad, y desde ese momento sus fechas no cambian. Un ejercicio cerrado no
 * admite ningún cambio: lo comprueba este servicio y, por su cuenta, la base de datos (V29).
 * <p>
 * Quien escribe en el libro llama a {@link #exigirAbierto}, que bloquea la fila del ejercicio en modo compartido:
 * un cierre (que la bloquea en exclusiva) espera a que terminen las escrituras en curso y al revés.
 */
@Service
public class EjerciciosContablesService {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final JdbcClient jdbc;
    private final EntidadService entidades;
    private final Auditor auditor;

    EjerciciosContablesService(JdbcClient jdbc, EntidadService entidades, Auditor auditor) {
        this.jdbc = jdbc;
        this.entidades = entidades;
        this.auditor = auditor;
    }

    record Ejercicio(int numero, LocalDate inicio, LocalDate fin, EstadoEjercicio estado, Instant cerrado,
            BigDecimal ingresos, BigDecimal gastos) {
        String etiqueta() {
            return inicio.getMonthValue() == 1 && inicio.getDayOfMonth() == 1 ? String.valueOf(numero)
                    : numero + "/" + (numero + 1);
        }

        String confirmacion() {
            return "CERRAR " + etiqueta();
        }
    }

    static LocalDate hoy() {
        return LocalDate.now(MADRID);
    }

    // --- Uso desde el libro -----------------------------------------------------------------------

    /**
     * Ejercicio al que pertenece la fecha, creándolo si hace falta. {@code 409 ejercicio_cerrado} si la fecha cae
     * en un ejercicio cerrado o antes de uno cerrado; {@code 409 ejercicio_descuadrado} si el inicio de ejercicio de
     * la entidad cambió y la fecha ya no encaja con los ejercicios usados.
     */
    int exigirAbierto(UUID entidad, LocalDate fecha) {
        int numero = ejercicioPara(entidad, fecha);
        String estado = jdbc.sql("""
                SELECT estado FROM ejercicio_contable WHERE entidad_id = :e AND ejercicio = :n FOR SHARE""")
                .param("e", entidad).param("n", numero).query(String.class).single();
        if (EstadoEjercicio.CERRADO.name().equals(estado)) {
            throw new ExcepcionNegocio(CodigoError.EJERCICIO_CERRADO);
        }
        return numero;
    }

    /** Número del ejercicio de la fecha (creado si no existía), sin exigir que esté abierto. */
    int ejercicioPara(UUID entidad, LocalDate fecha) {
        Optional<Integer> existente = jdbc.sql("""
                SELECT ejercicio FROM ejercicio_contable WHERE entidad_id = :e AND :f BETWEEN inicio AND fin""")
                .param("e", entidad).param("f", fecha).query(Integer.class).optional();
        if (existente.isPresent()) {
            return existente.get();
        }
        var config = entidades.inicioEjercicio();
        int numero = CalendarioCuotas.ejercicioDe(fecha, config);
        LocalDate inicio = CalendarioCuotas.inicio(numero, config);
        LocalDate fin = CalendarioCuotas.inicio(numero + 1, config).minusDays(1);
        boolean solapa = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM ejercicio_contable WHERE entidad_id = :e
                   AND (ejercicio = :n OR (inicio <= :fin AND fin >= :ini)))""")
                .param("e", entidad).param("n", numero).param("ini", inicio).param("fin", fin)
                .query(Boolean.class).single();
        if (solapa) {
            throw new ExcepcionNegocio(CodigoError.EJERCICIO_DESCUADRADO);
        }
        if (hayCerradoDesde(entidad, numero)) {
            throw new ExcepcionNegocio(CodigoError.EJERCICIO_CERRADO);
        }
        int creados = jdbc.sql("""
                INSERT INTO ejercicio_contable (entidad_id, ejercicio, inicio, fin) VALUES (:e, :n, :ini, :fin)
                ON CONFLICT (entidad_id, ejercicio) DO NOTHING""")
                .param("e", entidad).param("n", numero).param("ini", inicio).param("fin", fin).update();
        if (creados == 0) {
            // Otra petición lo ha creado a la vez: vale si es el mismo.
            return ejercicioPara(entidad, fecha);
        }
        return numero;
    }

    /** ¿Hay algún ejercicio cerrado igual o posterior al dado? */
    boolean hayCerradoDesde(UUID entidad, int numero) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM ejercicio_contable WHERE entidad_id = :e AND ejercicio >= :n AND estado = 'CERRADO')""")
                .param("e", entidad).param("n", numero).query(Boolean.class).single();
    }

    boolean estaCerrado(UUID entidad, int numero) {
        return buscar(entidad, numero).map(e -> e.estado() == EstadoEjercicio.CERRADO).orElse(false);
    }

    int actual(UUID entidad) {
        return ejercicioPara(entidad, hoy());
    }

    String etiqueta(UUID entidad, int numero) {
        return buscar(entidad, numero).map(Ejercicio::etiqueta).orElseGet(() -> {
            var config = entidades.inicioEjercicio();
            return CalendarioCuotas.etiqueta(numero, config);
        });
    }

    Optional<Ejercicio> buscar(UUID entidad, int numero) {
        return jdbc.sql("""
                SELECT ejercicio, inicio, fin, estado, cerrado, ingresos, gastos FROM ejercicio_contable
                 WHERE entidad_id = :e AND ejercicio = :n""")
                .param("e", entidad).param("n", numero).query(EjerciciosContablesService::fila).optional();
    }

    private static Ejercicio fila(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        OffsetDateTime cerrado = rs.getObject("cerrado", OffsetDateTime.class);
        return new Ejercicio(rs.getInt("ejercicio"), rs.getObject("inicio", LocalDate.class),
                rs.getObject("fin", LocalDate.class), EstadoEjercicio.valueOf(rs.getString("estado")),
                cerrado == null ? null : cerrado.toInstant(), rs.getBigDecimal("ingresos"), rs.getBigDecimal("gastos"));
    }

    // --- Pantalla de ejercicios -------------------------------------------------------------------

    /** Ejercicios usados (y el actual), del más reciente al más antiguo, con resultado y saldos. */
    @Transactional
    public List<EjercicioVista> listar() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        try {
            actual(entidad);
        } catch (ExcepcionNegocio descuadrado) {
            // Si el inicio de ejercicio cambió, se listan los ya usados; el aviso sale al escribir en el libro.
        }
        List<Ejercicio> filas = jdbc.sql("""
                SELECT ejercicio, inicio, fin, estado, cerrado, ingresos, gastos FROM ejercicio_contable
                 WHERE entidad_id = :e ORDER BY ejercicio DESC""")
                .param("e", entidad).query(EjerciciosContablesService::fila).list();
        List<EjercicioVista> vistas = new ArrayList<>();
        for (Ejercicio e : filas) {
            vistas.add(vista(entidad, e));
        }
        return vistas;
    }

    @Transactional(readOnly = true)
    public EjercicioVista detalle(int numero) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Ejercicio e = buscar(entidad, numero).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        return vista(entidad, e);
    }

    private EjercicioVista vista(UUID entidad, Ejercicio e) {
        BigDecimal[] totales = e.estado() == EstadoEjercicio.CERRADO ? new BigDecimal[] { e.ingresos(), e.gastos() }
                : totales(entidad, e.numero());
        List<SaldoCuenta> saldos = saldos(entidad, e.numero());
        boolean cerrable = e.estado() == EstadoEjercicio.ABIERTO && e.fin().isBefore(hoy())
                && !hayAbiertoAntes(entidad, e.numero());
        return new EjercicioVista(e.numero(), e.etiqueta(), e.inicio(), e.fin(), e.estado(), e.cerrado(), totales[0],
                totales[1], totales[0].subtract(totales[1]), saldos, cerrable, e.confirmacion());
    }

    private boolean hayAbiertoAntes(UUID entidad, int numero) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM ejercicio_contable WHERE entidad_id = :e AND ejercicio < :n AND estado = 'ABIERTO')""")
                .param("e", entidad).param("n", numero).query(Boolean.class).single();
    }

    /** Ingresos (rectificaciones incluidas) y gastos del ejercicio; los traspasos no cuentan. */
    BigDecimal[] totales(UUID entidad, int numero) {
        return jdbc.sql("""
                SELECT COALESCE(SUM(importe) FILTER (WHERE tipo = 'INGRESO'), 0),
                       COALESCE(SUM(importe) FILTER (WHERE tipo = 'GASTO'), 0)
                  FROM movimiento WHERE entidad_id = :e AND ejercicio = :n""")
                .param("e", entidad).param("n", numero)
                .query((rs, i) -> new BigDecimal[] { rs.getBigDecimal(1), rs.getBigDecimal(2) }).single();
    }

    /**
     * Saldo de cada cuenta en el ejercicio: el inicial es el de apertura de la cuenta más todo lo movido en los
     * ejercicios anteriores (desde el de apertura); las cuentas abiertas después del ejercicio no salen.
     */
    List<SaldoCuenta> saldos(UUID entidad, int numero) {
        return jdbc.sql("""
                SELECT c.id, c.nombre, c.tipo, c.archivada, c.saldo_apertura,
                       COALESCE(SUM(CASE WHEN m.ejercicio < :n THEN
                           CASE WHEN m.cuenta_destino_id = c.id OR m.tipo = 'INGRESO' THEN m.importe ELSE -m.importe END
                       END), 0) AS previo,
                       COALESCE(SUM(CASE WHEN m.ejercicio = :n AND (m.cuenta_destino_id = c.id OR m.tipo = 'INGRESO')
                           THEN m.importe END), 0) AS entradas,
                       COALESCE(SUM(CASE WHEN m.ejercicio = :n AND m.cuenta_id = c.id AND m.tipo <> 'INGRESO'
                           THEN m.importe END), 0) AS salidas
                  FROM cuenta_tesoreria c
                  LEFT JOIN movimiento m ON m.entidad_id = c.entidad_id AND (m.cuenta_id = c.id OR m.cuenta_destino_id = c.id)
                       AND m.ejercicio >= c.ejercicio_apertura AND m.ejercicio <= :n
                 WHERE c.entidad_id = :e AND c.ejercicio_apertura <= :n
                 GROUP BY c.id, c.nombre, c.tipo, c.archivada, c.saldo_apertura, c.orden
                 ORDER BY c.archivada, c.orden, lower(c.nombre)""")
                .param("e", entidad).param("n", numero)
                .query((rs, i) -> {
                    BigDecimal inicial = rs.getBigDecimal("saldo_apertura").add(rs.getBigDecimal("previo"));
                    BigDecimal entradas = rs.getBigDecimal("entradas");
                    BigDecimal salidas = rs.getBigDecimal("salidas");
                    return new SaldoCuenta(rs.getObject("id", UUID.class), rs.getString("nombre"),
                            es.mananta.tesoreria.api.TipoCuentaTesoreria.valueOf(rs.getString("tipo")),
                            rs.getBoolean("archivada"), inicial, entradas, salidas, inicial.add(entradas).subtract(salidas));
                }).list();
    }

    // --- Cierre -----------------------------------------------------------------------------------

    /**
     * Cierra un ejercicio terminado, con los anteriores ya cerrados y la confirmación escrita. Guarda el resultado y
     * los saldos finales; desde ese momento nada con fecha en él cambia. No se deshace.
     */
    @Transactional
    public EjercicioVista cerrar(int numero, String confirmacion) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Ejercicio e = jdbc.sql("""
                SELECT ejercicio, inicio, fin, estado, cerrado, ingresos, gastos FROM ejercicio_contable
                 WHERE entidad_id = :e AND ejercicio = :n FOR UPDATE""")
                .param("e", entidad).param("n", numero).query(EjerciciosContablesService::fila).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        if (e.estado() == EstadoEjercicio.CERRADO) {
            throw new ExcepcionNegocio(CodigoError.EJERCICIO_CERRADO);
        }
        if (!e.fin().isBefore(hoy())) {
            throw new ExcepcionNegocio(CodigoError.EJERCICIO_NO_TERMINADO);
        }
        if (hayAbiertoAntes(entidad, numero)) {
            throw new ExcepcionNegocio(CodigoError.EJERCICIO_ANTERIOR_ABIERTO);
        }
        String escrita = confirmacion == null ? "" : confirmacion.strip().replaceAll("\\s+", " ");
        if (!escrita.toUpperCase(Locale.ROOT).equals(e.confirmacion())) {
            throw new ExcepcionNegocio(CodigoError.CONFIRMACION_INCORRECTA);
        }
        BigDecimal[] totales = totales(entidad, numero);
        List<SaldoCuenta> saldos = saldos(entidad, numero);
        for (SaldoCuenta s : saldos) {
            jdbc.sql("INSERT INTO saldo_ejercicio (entidad_id, ejercicio, cuenta_id, saldo_final) VALUES (:e, :n, :c, :s)")
                    .param("e", entidad).param("n", numero).param("c", s.cuentaId()).param("s", s.saldoFinal()).update();
        }
        UUID usuario = ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
        jdbc.sql("""
                UPDATE ejercicio_contable SET estado = 'CERRADO', cerrado = now(), cerrado_por = :u, ingresos = :i, gastos = :g
                 WHERE entidad_id = :e AND ejercicio = :n""")
                .param("u", usuario).param("i", totales[0]).param("g", totales[1]).param("e", entidad).param("n", numero)
                .update();
        auditor.registrar("ejercicio.cerrar", "ejercicio", numero, Map.of("ingresos", totales[0].toPlainString(),
                "gastos", totales[1].toPlainString(), "cuentas", saldos.size()));
        return vista(entidad, buscar(entidad, numero).orElseThrow());
    }
}

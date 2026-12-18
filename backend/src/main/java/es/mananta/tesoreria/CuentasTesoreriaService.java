package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.cifrado.Cifrador;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.validacion.Identificadores;
import es.mananta.comun.validacion.NombreCatalogo;
import es.mananta.entidad.EntidadService;
import es.mananta.tesoreria.api.CuentaTesoreriaVista;
import es.mananta.tesoreria.api.DatosCuentaTesoreria;
import es.mananta.tesoreria.api.SaldoCuenta;
import es.mananta.tesoreria.api.TipoCuentaTesoreria;
import es.mananta.tesoreria.api.UsoCuenta;

/**
 * Cuentas de tesorería de la entidad activa (S33): caja y bancos. Al entrar por primera vez se crean «Caja» (para
 * los cobros en efectivo) y «Banco» (para transferencias y remesas, con el IBAN de la entidad si lo tiene). Una
 * cuenta no se borra: se archiva. El IBAN se guarda cifrado y solo sale enmascarado.
 */
@Service
public class CuentasTesoreriaService {

    private final JdbcClient jdbc;
    private final EntidadService entidades;
    private final EjerciciosContablesService ejercicios;
    private final Cifrador cifrador;
    private final Auditor auditor;

    CuentasTesoreriaService(JdbcClient jdbc, EntidadService entidades, EjerciciosContablesService ejercicios,
            Cifrador cifrador, Auditor auditor) {
        this.jdbc = jdbc;
        this.entidades = entidades;
        this.ejercicios = ejercicios;
        this.cifrador = cifrador;
        this.auditor = auditor;
    }

    record Cuenta(UUID id, TipoCuentaTesoreria tipo, String nombre, String ibanFinal, UsoCuenta uso, String codigoPgc,
            BigDecimal saldoApertura, int ejercicioApertura, boolean archivada, long version) {
    }

    private static final String COLUMNAS = """
            SELECT id, tipo, nombre, iban_final, uso, codigo_pgc, saldo_apertura, ejercicio_apertura, archivada, version
              FROM cuenta_tesoreria""";

    private static Cuenta fila(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        String uso = rs.getString("uso");
        return new Cuenta(rs.getObject("id", UUID.class), TipoCuentaTesoreria.valueOf(rs.getString("tipo")),
                rs.getString("nombre"), rs.getString("iban_final"), uso == null ? null : UsoCuenta.valueOf(uso),
                rs.getString("codigo_pgc"), rs.getBigDecimal("saldo_apertura"), rs.getInt("ejercicio_apertura"),
                rs.getBoolean("archivada"), rs.getLong("version"));
    }

    // --- Uso desde el libro -----------------------------------------------------------------------

    /** Crea «Caja» y «Banco» si la entidad aún no tiene ninguna cuenta. */
    void asegurarIniciales(UUID entidad) {
        boolean alguna = jdbc.sql("SELECT EXISTS (SELECT 1 FROM cuenta_tesoreria WHERE entidad_id = :e)")
                .param("e", entidad).query(Boolean.class).single();
        if (alguna) {
            return;
        }
        int apertura = ejercicios.actualSinCrear(entidad);
        String iban = entidades.detalle(entidad).map(d -> d.datos().iban()).filter(i -> i != null && !i.isBlank())
                .map(RemesasService::normalizarIban).orElse(null);
        insertar(entidad, UUID.randomUUID(), TipoCuentaTesoreria.CAJA, TextosTesoreria.texto("libro.cuenta.caja"), null,
                UsoCuenta.EFECTIVO, "570", BigDecimal.ZERO, apertura, 1);
        insertar(entidad, UUID.randomUUID(), TipoCuentaTesoreria.BANCO, TextosTesoreria.texto("libro.cuenta.banco"), iban,
                UsoCuenta.BANCO, "572", BigDecimal.ZERO, apertura, 2);
    }

    private void insertar(UUID entidad, UUID id, TipoCuentaTesoreria tipo, String nombre, String iban, UsoCuenta uso,
            String pgc, BigDecimal saldo, int apertura, int orden) {
        jdbc.sql("""
                INSERT INTO cuenta_tesoreria (id, entidad_id, tipo, nombre, iban_cifrado, iban_final, uso, codigo_pgc,
                       saldo_apertura, ejercicio_apertura, orden)
                VALUES (:id, :e, :t, :n, :ic, :if, :u, :p, :s, :a, :o) ON CONFLICT DO NOTHING""")
                .param("id", id).param("e", entidad).param("t", tipo.name()).param("n", nombre)
                .param("ic", iban == null ? null : cifrador.cifrar(iban))
                .param("if", iban == null ? null : RemesasService.finalIban(iban))
                .param("u", uso == null ? null : uso.name()).param("p", pgc).param("s", saldo).param("a", apertura)
                .param("o", orden).update();
    }

    /**
     * Un apunte automático (cobro, remesa) puede llevar fecha de un ejercicio anterior a la apertura de su cuenta: por
     * ejemplo, un cobro de diciembre registrado en enero, con Caja y Banco creadas ese mes. Para que el saldo lo
     * recoja, la apertura de la cuenta se adelanta a ese ejercicio. Es seguro: quien llama ya ha comprobado que ese
     * ejercicio está abierto, y entonces ninguno posterior puede estar cerrado.
     */
    void cubrirEjercicio(UUID entidad, UUID cuenta, int ejercicio) {
        jdbc.sql("""
                UPDATE cuenta_tesoreria SET ejercicio_apertura = :j, version = version + 1
                 WHERE entidad_id = :e AND id = :c AND ejercicio_apertura > :j""")
                .param("j", ejercicio).param("e", entidad).param("c", cuenta).update();
    }

    /** La cuenta que recibe los cobros de ese uso (creando las iniciales si hace falta). */
    Cuenta paraUso(UUID entidad, UsoCuenta uso) {
        asegurarIniciales(entidad);
        return jdbc.sql(COLUMNAS + " WHERE entidad_id = :e AND uso = :u").param("e", entidad).param("u", uso.name())
                .query(CuentasTesoreriaService::fila).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.CUENTA_NO_VALIDA,
                        "Ninguna cuenta está marcada para recibir estos cobros. Revísalo en Tesorería → Cuentas."));
    }

    Optional<Cuenta> buscar(UUID entidad, UUID id) {
        return jdbc.sql(COLUMNAS + " WHERE entidad_id = :e AND id = :id").param("e", entidad).param("id", id)
                .query(CuentasTesoreriaService::fila).optional();
    }

    // --- Pantalla de cuentas ----------------------------------------------------------------------

    @Transactional
    public List<CuentaTesoreriaVista> listar() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        asegurarIniciales(entidad);
        int actual = ejercicios.actualSinCrear(entidad);
        Map<UUID, BigDecimal> saldos = new HashMap<>();
        for (SaldoCuenta s : ejercicios.saldos(entidad, actual)) {
            saldos.put(s.cuentaId(), s.saldoFinal());
        }
        return jdbc.sql(COLUMNAS + " WHERE entidad_id = :e ORDER BY archivada, orden, lower(nombre)")
                .param("e", entidad).query(CuentasTesoreriaService::fila).list().stream()
                .map(c -> vista(entidad, c, saldos.getOrDefault(c.id(), c.saldoApertura()))).toList();
    }

    @Transactional
    public CuentaTesoreriaVista crear(DatosCuentaTesoreria datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        asegurarIniciales(entidad);
        String nombre = nombreLibre(entidad, datos.nombre(), null);
        int apertura = aperturaValida(entidad, datos.ejercicioApertura(), null);
        UUID id = UUID.randomUUID();
        String iban = datos.iban() == null || datos.iban().isBlank() ? null
                : RemesasService.normalizarIban(Identificadores.normalizar(datos.iban()));
        if (datos.uso() != null) {
            quitarUso(entidad, datos.uso());
        }
        int orden = jdbc.sql("SELECT COALESCE(MAX(orden), 0) + 1 FROM cuenta_tesoreria WHERE entidad_id = :e")
                .param("e", entidad).query(Integer.class).single();
        insertar(entidad, id, datos.tipo(), nombre, iban, datos.uso(), pgc(datos.codigoPgc()), saldo(datos.saldoApertura()),
                apertura, orden);
        auditor.registrar("cuenta_tesoreria.crear", "cuenta_tesoreria", id, Map.of("nombre", nombre,
                "saldo_apertura", saldo(datos.saldoApertura()).toPlainString()));
        return vistaDe(entidad, id);
    }

    @Transactional
    public CuentaTesoreriaVista modificar(UUID id, DatosCuentaTesoreria datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Cuenta c = bloquear(entidad, id);
        if (datos.version() == null || datos.version() != c.version()) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO,
                    "Otra persona ha cambiado esta cuenta. Recarga la página y vuelve a intentarlo.");
        }
        String nombre = nombreLibre(entidad, datos.nombre(), id);
        BigDecimal nuevoSaldo = datos.saldoApertura() == null ? c.saldoApertura() : saldo(datos.saldoApertura());
        int apertura = datos.ejercicioApertura() == null ? c.ejercicioApertura()
                : datos.ejercicioApertura();
        boolean cambiaApertura = apertura != c.ejercicioApertura() || nuevoSaldo.compareTo(c.saldoApertura()) != 0;
        if (cambiaApertura) {
            if (ejercicios.estaCerrado(entidad, c.ejercicioApertura())) {
                throw new ExcepcionNegocio(CodigoError.EJERCICIO_CERRADO);
            }
            aperturaValida(entidad, apertura, id);
        }
        if (c.uso() != null && datos.uso() != c.uso()) {
            throw new ExcepcionNegocio(CodigoError.CUENTA_EN_USO);
        }
        if (datos.uso() != null && datos.uso() != c.uso()) {
            if (c.archivada()) {
                throw new ExcepcionNegocio(CodigoError.CUENTA_NO_VALIDA);
            }
            quitarUso(entidad, datos.uso());
        }
        String ibanCifrado = null;
        String ibanFinal = c.ibanFinal();
        boolean cambiaIban = false;
        if (Boolean.TRUE.equals(datos.quitarIban())) {
            cambiaIban = true;
            ibanFinal = null;
        } else if (datos.iban() != null && !datos.iban().isBlank()) {
            String iban = RemesasService.normalizarIban(Identificadores.normalizar(datos.iban()));
            cambiaIban = true;
            ibanCifrado = cifrador.cifrar(iban);
            ibanFinal = RemesasService.finalIban(iban);
        }
        jdbc.sql("""
                UPDATE cuenta_tesoreria SET tipo = :t, nombre = :n, uso = :u, codigo_pgc = :p, saldo_apertura = :s,
                       ejercicio_apertura = :a, version = version + 1,
                       iban_cifrado = CASE WHEN :ci THEN :ic ELSE iban_cifrado END,
                       iban_final = CASE WHEN :ci THEN :if ELSE iban_final END
                 WHERE entidad_id = :e AND id = :id""")
                .param("t", datos.tipo().name()).param("n", nombre).param("u", datos.uso() == null ? null : datos.uso().name())
                .param("p", pgc(datos.codigoPgc())).param("s", nuevoSaldo).param("a", apertura)
                .param("ci", cambiaIban).param("ic", ibanCifrado).param("if", ibanFinal)
                .param("e", entidad).param("id", id).update();
        auditor.registrar("cuenta_tesoreria.modificar", "cuenta_tesoreria", id, Map.of("nombre", nombre,
                "saldo_apertura", nuevoSaldo.toPlainString(), "ejercicio_apertura", apertura, "iban_cambiado", cambiaIban));
        return vistaDe(entidad, id);
    }

    /** Archiva o recupera una cuenta. La que recibe cobros no se archiva ({@code 409 cuenta_en_uso}). */
    @Transactional
    public CuentaTesoreriaVista archivar(UUID id, boolean archivada) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Cuenta c = bloquear(entidad, id);
        if (archivada && c.uso() != null) {
            throw new ExcepcionNegocio(CodigoError.CUENTA_EN_USO);
        }
        jdbc.sql("UPDATE cuenta_tesoreria SET archivada = :a, version = version + 1 WHERE entidad_id = :e AND id = :id")
                .param("a", archivada).param("e", entidad).param("id", id).update();
        auditor.registrar(archivada ? "cuenta_tesoreria.archivar" : "cuenta_tesoreria.recuperar", "cuenta_tesoreria",
                id, Map.of("nombre", c.nombre()));
        return vistaDe(entidad, id);
    }

    // --- Auxiliares -------------------------------------------------------------------------------

    private Cuenta bloquear(UUID entidad, UUID id) {
        return jdbc.sql(COLUMNAS + " WHERE entidad_id = :e AND id = :id FOR UPDATE").param("e", entidad).param("id", id)
                .query(CuentasTesoreriaService::fila).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private void quitarUso(UUID entidad, UsoCuenta uso) {
        jdbc.sql("UPDATE cuenta_tesoreria SET uso = NULL, version = version + 1 WHERE entidad_id = :e AND uso = :u")
                .param("e", entidad).param("u", uso.name()).update();
    }

    private String nombreLibre(UUID entidad, String nombre, UUID excepto) {
        String limpio = NombreCatalogo.normalizar(nombre);
        if (limpio.length() > 80) {
            throw ExcepcionNegocio.campoInvalido("nombre", "El nombre tiene 80 caracteres como mucho.");
        }
        boolean repetido = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM cuenta_tesoreria WHERE entidad_id = :e AND lower(nombre) = lower(:n)
                   AND (CAST(:x AS UUID) IS NULL OR id <> :x))""")
                .param("e", entidad).param("n", limpio).param("x", excepto).query(Boolean.class).single();
        if (repetido) {
            throw new ExcepcionNegocio(CodigoError.NOMBRE_REPETIDO);
        }
        return limpio;
    }

    /**
     * Ejercicio de apertura válido: no posterior al actual, posterior a cualquier ejercicio cerrado y, si la cuenta
     * ya tiene movimientos, no posterior al primero de ellos.
     */
    private int aperturaValida(UUID entidad, Integer pedido, UUID cuenta) {
        int actual = ejercicios.actual(entidad);
        int apertura = pedido == null ? actual : pedido;
        if (apertura > actual || apertura < actual - 50) {
            throw ExcepcionNegocio.campoInvalido("ejercicioApertura", "El ejercicio de apertura no puede ser posterior al actual.");
        }
        if (ejercicios.hayCerradoDesde(entidad, apertura)) {
            throw new ExcepcionNegocio(CodigoError.EJERCICIO_CERRADO);
        }
        if (cuenta != null) {
            int primero = jdbc.sql("""
                    SELECT COALESCE(MIN(ejercicio), 2147483647) FROM movimiento WHERE entidad_id = :e AND (cuenta_id = :c OR cuenta_destino_id = :c)""")
                    .param("e", entidad).param("c", cuenta).query(Integer.class).single();
            if (apertura > primero) {
                throw ExcepcionNegocio.campoInvalido("ejercicioApertura",
                        "La cuenta ya tiene movimientos en un ejercicio anterior a ese.");
            }
        }
        return apertura;
    }

    private CuentaTesoreriaVista vistaDe(UUID entidad, UUID id) {
        Cuenta c = buscar(entidad, id).orElseThrow();
        int actual = ejercicios.actualSinCrear(entidad);
        BigDecimal saldo = ejercicios.saldos(entidad, actual).stream().filter(s -> s.cuentaId().equals(id))
                .map(SaldoCuenta::saldoFinal).findFirst().orElse(c.saldoApertura());
        return vista(entidad, c, saldo);
    }

    private CuentaTesoreriaVista vista(UUID entidad, Cuenta c, BigDecimal saldo) {
        return new CuentaTesoreriaVista(c.id(), c.tipo(), c.nombre(),
                c.ibanFinal() == null ? null : "**** " + c.ibanFinal(), c.uso(), c.codigoPgc(), c.saldoApertura(),
                c.ejercicioApertura(), ejercicios.etiqueta(entidad, c.ejercicioApertura()),
                !ejercicios.estaCerrado(entidad, c.ejercicioApertura()), c.archivada(), saldo, c.version());
    }

    private static String pgc(String codigo) {
        return codigo == null || codigo.isBlank() ? null : codigo.strip();
    }

    private static BigDecimal saldo(BigDecimal s) {
        return s == null ? BigDecimal.ZERO : s;
    }
}

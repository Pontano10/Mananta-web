package es.mananta.facturacion;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.cifrado.Cifrador;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.ServicioFicheros;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.InterceptorPermisos;
import es.mananta.comun.seguridad.LimitadorPeticiones;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.validacion.Identificadores;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.DatosEntidad;
import es.mananta.entidad.api.EntidadDetalle;
import es.mananta.facturacion.LibroRegistros.Cadena;
import es.mananta.facturacion.RegistroXml.IdFactura;
import es.mananta.facturacion.api.CausaRectificacion;
import es.mananta.facturacion.api.DatosDestinatario;
import es.mananta.facturacion.api.DatosFactura;
import es.mananta.facturacion.api.DatosLineaFactura;
import es.mananta.facturacion.api.DatosRectificacion;
import es.mananta.facturacion.api.DeclaracionResponsable;
import es.mananta.facturacion.api.EstadoEnvioFactura;
import es.mananta.facturacion.api.EstadoFactura;
import es.mananta.facturacion.api.EstadoFacturacion;
import es.mananta.facturacion.api.FacturaDetalle;
import es.mananta.facturacion.api.FacturaResumen;
import es.mananta.facturacion.api.PaginaFacturas;
import es.mananta.facturacion.api.TipoFactura;
import es.mananta.facturacion.api.TratamientoIva;

/**
 * Facturas emitidas de la entidad activa (S43). Una factura no se edita ni se borra: se rectifica (por diferencias) o se
 * anula. Cada operación deja su registro encadenado en la misma transacción; el envío a Hacienda va aparte
 * ({@link EnvioRegistros}), así que facturar no depende de que la AEAT conteste.
 */
@Service
public class FacturasService {

    static final int TAMANO_PAGINA = 50;
    /** Límite general de una factura simplificada, IVA incluido (art. 4 del RD 1619/2012). */
    static final BigDecimal MAXIMO_SIMPLIFICADA = new BigDecimal("400.00");
    static final int DESCARGAS_POR_MINUTO = 20;
    /** Antigüedad máxima de la fecha de la operación. */
    static final int ANIOS_OPERACION = 4;
    private static final int MAX_NOMBRE = 120;

    private final JdbcClient jdbc;
    private final LibroRegistros libro;
    private final EntidadService entidades;
    private final ServicioFicheros ficheros;
    private final Cifrador cifrador;
    private final LimitadorPeticiones limitador;
    private final Auditor auditor;
    private final PropiedadesFacturacion propiedades;

    FacturasService(JdbcClient jdbc, LibroRegistros libro, EntidadService entidades, ServicioFicheros ficheros,
            Cifrador cifrador, LimitadorPeticiones limitador, Auditor auditor, PropiedadesFacturacion propiedades) {
        this.jdbc = jdbc;
        this.libro = libro;
        this.entidades = entidades;
        this.ficheros = ficheros;
        this.cifrador = cifrador;
        this.limitador = limitador;
        this.auditor = auditor;
        this.propiedades = propiedades;
    }

    /** Fichero generado para descargar. */
    public record Descarga(byte[] contenido, String nombre) {
    }

    /** Factura leída de la base, con el destinatario sin descifrar. */
    record Factura(UUID id, String numero, TipoFactura tipo, LocalDate fecha, LocalDate fechaOperacion, String emisorNif,
            String emisorNombre, String emisorDomicilio, String destinatario, String nifCifrado, String domicilioCifrado,
            BigDecimal base, BigDecimal cuota, BigDecimal total, UUID rectifica, String motivoRectificacion,
            EstadoFactura estado, Instant anulada, String motivoAnulacion) {

        IdFactura identificacion() {
            return new IdFactura(emisorNif, numero, fecha);
        }
    }

    // --- Lectura ---------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public PaginaFacturas listar(Integer anio, int pagina) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (pagina < 0) {
            throw ExcepcionNegocio.campoInvalido("pagina", "La página no puede ser negativa.");
        }
        int elegido = anio == null ? LocalDate.now(RegistroXml.MADRID).getYear() : anio;
        if (elegido < 2000 || elegido > 2100) {
            throw ExcepcionNegocio.campoInvalido("anio", "Año no válido.");
        }
        Map<String, Object> p = Map.of("e", entidad, "t", libro.entorno(), "ini", LocalDate.of(elegido, 1, 1), "fin",
                LocalDate.of(elegido, 12, 31));
        String donde = " WHERE f.entidad_id = :e AND f.entorno = :t AND f.fecha_expedicion BETWEEN :ini AND :fin\n";
        record Totales(long numero, BigDecimal importe) {
        }
        Totales t = jdbc.sql("SELECT count(*), COALESCE(SUM(f.importe_total) FILTER (WHERE f.estado = 'VIGENTE'), 0)"
                + " FROM factura_emitida f" + donde).params(p)
                .query((rs, n) -> new Totales(rs.getLong(1), rs.getBigDecimal(2))).single();
        List<FacturaResumen> elementos = jdbc.sql("""
                SELECT f.id, f.numero, f.tipo, f.fecha_expedicion, f.destinatario_nombre, f.importe_total, f.estado,
                       (SELECT r.estado FROM factura_registro r WHERE r.entidad_id = f.entidad_id AND r.factura_id = f.id
                         ORDER BY r.secuencia DESC LIMIT 1) AS envio
                  FROM factura_emitida f""" + donde + """
                 ORDER BY f.fecha_expedicion DESC, f.creado DESC, f.numero DESC LIMIT :l OFFSET :o""").params(p)
                .param("l", TAMANO_PAGINA).param("o", (long) pagina * TAMANO_PAGINA)
                .query((rs, n) -> new FacturaResumen(rs.getObject("id", UUID.class), rs.getString("numero"),
                        TipoFactura.valueOf(rs.getString("tipo")), rs.getObject("fecha_expedicion", LocalDate.class),
                        rs.getString("destinatario_nombre"), rs.getBigDecimal("importe_total"),
                        EstadoFactura.valueOf(rs.getString("estado")),
                        EstadoEnvioFactura.valueOf(rs.getString("envio"))))
                .list();
        return new PaginaFacturas(elementos, pagina, TAMANO_PAGINA, t.numero(), t.importe());
    }

    @Transactional(readOnly = true)
    public FacturaDetalle ver(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return detalle(entidad, buscar(entidad, id));
    }

    private Factura buscar(UUID entidad, UUID id) {
        return jdbc.sql("SELECT * FROM factura_emitida WHERE entidad_id = :e AND entorno = :t AND id = :id")
                .param("e", entidad).param("t", libro.entorno()).param("id", id).query(FacturasService::factura)
                .optional().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static Factura factura(ResultSet rs, int n) throws SQLException {
        return new Factura(rs.getObject("id", UUID.class), rs.getString("numero"),
                TipoFactura.valueOf(rs.getString("tipo")), rs.getObject("fecha_expedicion", LocalDate.class),
                rs.getObject("fecha_operacion", LocalDate.class), rs.getString("emisor_nif"),
                rs.getString("emisor_nombre"), rs.getString("emisor_domicilio"), rs.getString("destinatario_nombre"),
                rs.getString("destinatario_nif_cifrado"), rs.getString("destinatario_domicilio_cifrado"),
                rs.getBigDecimal("base_total"), rs.getBigDecimal("cuota_total"), rs.getBigDecimal("importe_total"),
                rs.getObject("rectifica_id", UUID.class), rs.getString("motivo_rectificacion"),
                EstadoFactura.valueOf(rs.getString("estado")), instante(rs, "anulada"),
                rs.getString("motivo_anulacion"));
    }

    private static Instant instante(ResultSet rs, String columna) throws SQLException {
        OffsetDateTime valor = rs.getObject(columna, OffsetDateTime.class);
        return valor == null ? null : valor.toInstant();
    }

    private List<FacturaDetalle.Linea> lineas(UUID entidad, UUID factura) {
        return jdbc.sql("""
                SELECT descripcion, base, tratamiento FROM factura_emitida_linea
                 WHERE entidad_id = :e AND factura_id = :f ORDER BY orden""")
                .param("e", entidad).param("f", factura)
                .query((rs, n) -> new FacturaDetalle.Linea(rs.getString(1), rs.getBigDecimal(2),
                        TratamientoIva.valueOf(rs.getString(3)))).list();
    }

    /** Registros de la factura, del más antiguo al más reciente. */
    private List<FacturaDetalle.Registro> registros(UUID entidad, UUID factura) {
        return jdbc.sql("""
                SELECT tipo, momento, estado, codigo_error, error, csv FROM factura_registro
                 WHERE entidad_id = :e AND factura_id = :f ORDER BY secuencia""")
                .param("e", entidad).param("f", factura)
                .query((rs, n) -> new FacturaDetalle.Registro("ANULACION".equals(rs.getString("tipo")),
                        instante(rs, "momento"), EstadoEnvioFactura.valueOf(rs.getString("estado")),
                        rs.getString("codigo_error"), rs.getString("error"), rs.getString("csv")))
                .list();
    }

    private record Rectificativa(UUID id, String numero, EstadoFactura estado) {
    }

    private List<Rectificativa> rectificativas(UUID entidad, UUID factura) {
        return jdbc.sql("""
                SELECT id, numero, estado FROM factura_emitida WHERE entidad_id = :e AND rectifica_id = :f
                 ORDER BY creado, numero""")
                .param("e", entidad).param("f", factura)
                .query((rs, n) -> new Rectificativa(rs.getObject(1, UUID.class), rs.getString(2),
                        EstadoFactura.valueOf(rs.getString(3)))).list();
    }

    private FacturaDetalle detalle(UUID entidad, Factura f) {
        boolean editar = InterceptorPermisos.cumple(ContextoEntidad.permisos(), Modulo.FACTURACION, NivelPermiso.EDITAR);
        List<FacturaDetalle.Linea> lineas = lineas(entidad, f.id());
        List<FacturaDetalle.Registro> registros = registros(entidad, f.id());
        List<Rectificativa> rectificativas = rectificativas(entidad, f.id());
        FacturaDetalle.Destinatario destinatario = null;
        if (f.destinatario() != null) {
            String nif = cifrador.descifrar(f.nifCifrado());
            destinatario = editar
                    ? new FacturaDetalle.Destinatario(f.destinatario(), nif, cifrador.descifrar(f.domicilioCifrado()))
                    : new FacturaDetalle.Destinatario(f.destinatario(), "*".repeat(nif.length() - 4)
                            + nif.substring(nif.length() - 4), null);
        }
        EstadoEnvioFactura envio = registros.getLast().estado();
        boolean vigente = f.estado() == EstadoFactura.VIGENTE;
        boolean respondida = envio != EstadoEnvioFactura.PENDIENTE;
        boolean rectificada = rectificativas.stream().anyMatch(r -> r.estado() == EstadoFactura.VIGENTE);
        return new FacturaDetalle(f.id(), f.numero(), f.tipo(), f.fecha(), f.fechaOperacion(), destinatario, lineas,
                CalculoFactura.de(lineas).desglose(), f.base(), f.cuota(), f.total(),
                f.rectifica() == null ? null
                        : new FacturaDetalle.Referencia(f.rectifica(), buscar(entidad, f.rectifica()).numero()),
                f.motivoRectificacion(),
                rectificativas.stream().map(r -> new FacturaDetalle.Referencia(r.id(), r.numero())).toList(), f.estado(),
                f.motivoAnulacion(), f.anulada(), envio, registros,
                editar && vigente && !f.tipo().rectificativa() && aceptada(envio),
                editar && vigente && respondida && !rectificada, editar && reenviable(envio));
    }

    private static boolean aceptada(EstadoEnvioFactura envio) {
        return envio == EstadoEnvioFactura.ACEPTADO || envio == EstadoEnvioFactura.ACEPTADO_CON_ERRORES;
    }

    private static boolean reenviable(EstadoEnvioFactura envio) {
        return envio == EstadoEnvioFactura.RECHAZADO || envio == EstadoEnvioFactura.ACEPTADO_CON_ERRORES;
    }

    // --- Emisión ---------------------------------------------------------------------------------

    /** Emisor de hoy, listo para facturar. */
    private record Emisor(String nif, String nombre, String domicilio) {
    }

    private Optional<Emisor> emisor(UUID entidad) {
        DatosEntidad d = entidades.detalle(entidad).map(EntidadDetalle::datos)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        boolean completo = Identificadores.esNifValido(d.cif())
                && Stream.of(d.nombre(), d.direccion(), d.codigoPostal(), d.localidad())
                        .allMatch(x -> x != null && !x.isBlank());
        if (!completo) {
            return Optional.empty();
        }
        return Optional.of(new Emisor(Identificadores.normalizarDocumento(d.cif()),
                RegistroXml.recortar(d.nombre().strip(), MAX_NOMBRE),
                d.direccion().strip() + ", " + d.codigoPostal() + " " + d.localidad().strip()));
    }

    private Emisor emisorObligatorio(UUID entidad) {
        return emisor(entidad).orElseThrow(() -> new ExcepcionNegocio(CodigoError.DATOS_FISCALES_INCOMPLETOS));
    }

    /** Emite una factura completa (con destinatario) o simplificada (sin él). Repetir la clave devuelve la misma. */
    @Transactional
    public FacturaDetalle emitir(DatosFactura datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        List<FacturaDetalle.Linea> lineas = limpiar(datos.lineas());
        for (int i = 0; i < lineas.size(); i++) {
            if (lineas.get(i).base().signum() < 0) {
                throw ExcepcionNegocio.campoInvalido("lineas[" + i + "].base",
                        "El importe debe ser mayor que 0. Para descontar algo ya facturado, haz una rectificativa.");
            }
        }
        CalculoFactura calculo = CalculoFactura.de(lineas);
        boolean simplificada = datos.destinatario() == null;
        if (simplificada && calculo.total().compareTo(MAXIMO_SIMPLIFICADA) > 0) {
            throw ExcepcionNegocio.campoInvalido("destinatario",
                    "Una factura de más de 400 € necesita los datos del destinatario.");
        }
        DatosDestinatario destinatario = simplificada ? null : limpiar(datos.destinatario());
        Emisor emisor = emisorObligatorio(entidad);
        Cadena cadena = libro.abrir(entidad);
        Optional<FacturaDetalle> repetida = repetida(entidad, datos.clave());
        if (repetida.isPresent()) {
            return repetida.get();
        }
        LocalDate operacion = datos.fechaOperacion();
        if (operacion != null) {
            if (operacion.isAfter(cadena.hoy())) {
                throw ExcepcionNegocio.campoInvalido("fechaOperacion", "La fecha no puede ser futura.");
            }
            if (operacion.isBefore(cadena.hoy().minusYears(ANIOS_OPERACION))) {
                throw ExcepcionNegocio.campoInvalido("fechaOperacion", "La fecha es demasiado antigua.");
            }
            operacion = operacion.equals(cadena.hoy()) ? null : operacion;
        }
        TipoFactura tipo = simplificada ? TipoFactura.F2 : TipoFactura.F1;
        Factura f = nueva(cadena, tipo, operacion, emisor, destinatario == null ? null : destinatario.nombre(),
                destinatario == null ? null : cifrador.cifrar(destinatario.nif()),
                destinatario == null ? null : cifrador.cifrar(destinatario.domicilio()), calculo, null, null);
        guardar(entidad, f, datos.clave(), lineas);
        libro.alta(cadena, f.id(), alta(f, f.emisorNombre(), lineas, null, false, null));
        auditor.registrar("factura.emitir", "factura_emitida", f.id(),
                Map.of("numero", f.numero(), "tipo", tipo.name(), "importe", f.total().toPlainString()));
        return detalle(entidad, f);
    }

    /** Rectifica por diferencias una factura original que Hacienda ya ha aceptado. */
    @Transactional
    public FacturaDetalle rectificar(UUID id, DatosRectificacion datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        List<FacturaDetalle.Linea> lineas = limpiar(datos.lineas());
        Emisor emisor = emisorObligatorio(entidad);
        Cadena cadena = libro.abrir(entidad);
        Factura original = buscar(entidad, id);
        Optional<FacturaDetalle> repetida = repetida(entidad, datos.clave());
        if (repetida.isPresent()) {
            return repetida.get();
        }
        if (original.tipo().rectificativa()) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_NO_RECTIFICABLE);
        }
        exigirVigente(original);
        EstadoEnvioFactura envio = registros(entidad, id).getLast().estado();
        if (!aceptada(envio)) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_SIN_RESPUESTA, envio == EstadoEnvioFactura.PENDIENTE
                    ? CodigoError.FACTURA_SIN_RESPUESTA.mensaje()
                    : "Hacienda ha rechazado esta factura: reenvíala o anúlala antes de rectificarla.");
        }
        comprobarResultado(entidad, original, lineas);
        TipoFactura tipo = original.tipo() == TipoFactura.F2 ? TipoFactura.R5
                : datos.causa() == CausaRectificacion.IMPORTE_O_IVA ? TipoFactura.R1 : TipoFactura.R4;
        String motivo = datos.motivo().strip();
        Factura f = nueva(cadena, tipo, null, emisor, original.destinatario(), original.nifCifrado(),
                original.domicilioCifrado(), CalculoFactura.de(lineas), original.id(), motivo);
        guardar(entidad, f, datos.clave(), lineas);
        libro.alta(cadena, f.id(), alta(f, f.emisorNombre(), lineas, original.identificacion(), false, null));
        auditor.registrar("factura.rectificar", "factura_emitida", f.id(), Map.of("numero", f.numero(), "rectifica",
                original.numero(), "tipo", tipo.name(), "importe", f.total().toPlainString()));
        return detalle(entidad, f);
    }

    /** Lo ya facturado más todas las diferencias no puede quedar en negativo para ningún tipo de IVA. */
    private void comprobarResultado(UUID entidad, Factura original, List<FacturaDetalle.Linea> lineas) {
        Map<TratamientoIva, BigDecimal> saldo = jdbc.sql("""
                SELECT l.tratamiento, SUM(l.base) FROM factura_emitida f
                  JOIN factura_emitida_linea l ON l.entidad_id = f.entidad_id AND l.factura_id = f.id
                 WHERE f.entidad_id = :e AND f.estado = 'VIGENTE' AND (f.id = :f OR f.rectifica_id = :f)
                 GROUP BY l.tratamiento""")
                .param("e", entidad).param("f", original.id())
                .query((rs, n) -> Map.entry(TratamientoIva.valueOf(rs.getString(1)), rs.getBigDecimal(2))).list()
                .stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        for (int i = 0; i < lineas.size(); i++) {
            FacturaDetalle.Linea l = lineas.get(i);
            if (saldo.merge(l.tratamiento(), l.base(), BigDecimal::add).signum() < 0) {
                throw ExcepcionNegocio.campoInvalido("lineas[" + i + "].base",
                        "Descuentas más de lo que se facturó con ese IVA.");
            }
        }
    }

    private Factura nueva(Cadena cadena, TipoFactura tipo, LocalDate operacion, Emisor emisor, String destinatario,
            String nifCifrado, String domicilioCifrado, CalculoFactura c, UUID rectifica, String motivo) {
        return new Factura(UUID.randomUUID(), libro.numerar(cadena, tipo.serie()), tipo, cadena.hoy(), operacion,
                emisor.nif(), emisor.nombre(), emisor.domicilio(), destinatario, nifCifrado, domicilioCifrado, c.base(),
                c.cuota(), c.total(), rectifica, motivo, EstadoFactura.VIGENTE, null, null);
    }

    private void guardar(UUID entidad, Factura f, UUID clave, List<FacturaDetalle.Linea> lineas) {
        Map<String, Object> p = new HashMap<>();
        p.put("id", f.id());
        p.put("e", entidad);
        p.put("t", libro.entorno());
        p.put("num", f.numero());
        p.put("tipo", f.tipo().name());
        p.put("fe", f.fecha());
        p.put("fo", f.fechaOperacion());
        p.put("en", f.emisorNif());
        p.put("eno", f.emisorNombre());
        p.put("ed", f.emisorDomicilio());
        p.put("dn", f.destinatario());
        p.put("dnif", f.nifCifrado());
        p.put("dd", f.domicilioCifrado());
        p.put("b", f.base());
        p.put("c", f.cuota());
        p.put("i", f.total());
        p.put("r", f.rectifica());
        p.put("mr", f.motivoRectificacion());
        p.put("cl", clave);
        p.put("u", usuario());
        jdbc.sql("""
                INSERT INTO factura_emitida (id, entidad_id, entorno, numero, tipo, fecha_expedicion, fecha_operacion,
                       emisor_nif, emisor_nombre, emisor_domicilio, destinatario_nombre, destinatario_nif_cifrado,
                       destinatario_domicilio_cifrado, base_total, cuota_total, importe_total, rectifica_id,
                       motivo_rectificacion, clave_idempotencia, creado_por)
                VALUES (:id, :e, :t, :num, :tipo, :fe, :fo, :en, :eno, :ed, :dn, :dnif, :dd, :b, :c, :i, :r, :mr, :cl,
                       :u)""").params(p).update();
        for (int i = 0; i < lineas.size(); i++) {
            jdbc.sql("""
                    INSERT INTO factura_emitida_linea (entidad_id, factura_id, orden, descripcion, base, tratamiento)
                    VALUES (:e, :f, :o, :d, :b, :t)""")
                    .param("e", entidad).param("f", f.id()).param("o", i + 1).param("d", lineas.get(i).descripcion())
                    .param("b", lineas.get(i).base()).param("t", lineas.get(i).tratamiento().name()).update();
        }
    }

    private Optional<FacturaDetalle> repetida(UUID entidad, UUID clave) {
        return jdbc.sql("""
                SELECT * FROM factura_emitida WHERE entidad_id = :e AND entorno = :t AND clave_idempotencia = :c""")
                .param("e", entidad).param("t", libro.entorno()).param("c", clave).query(FacturasService::factura)
                .optional().map(f -> detalle(entidad, f));
    }

    private RegistroXml.Alta alta(Factura f, String emisor, List<FacturaDetalle.Linea> lineas, IdFactura rectifica,
            boolean subsanacion, String rechazoPrevio) {
        return new RegistroXml.Alta(f.identificacion(), emisor, subsanacion, rechazoPrevio, f.tipo(), rectifica,
                f.fechaOperacion(),
                lineas.stream().map(FacturaDetalle.Linea::descripcion).distinct().collect(Collectors.joining("; ")),
                f.destinatario(), cifrador.descifrar(f.nifCifrado()), CalculoFactura.de(lineas).desglose(), f.cuota(),
                f.total());
    }

    // --- Anulación y reenvío ---------------------------------------------------------------------

    /**
     * Anula una factura emitida por error (la operación nunca existió). Si la operación existió y cambió, lo correcto es
     * rectificarla. Espera a que Hacienda haya contestado al alta, para saber si hay algo que anular allí.
     */
    @Transactional
    public FacturaDetalle anular(UUID id, String motivo) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Cadena cadena = libro.abrir(entidad);
        Factura f = buscar(entidad, id);
        exigirVigente(f);
        if (registros(entidad, id).getLast().estado() == EstadoEnvioFactura.PENDIENTE) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_SIN_RESPUESTA);
        }
        if (rectificativas(entidad, id).stream().anyMatch(r -> r.estado() == EstadoFactura.VIGENTE)) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_CON_RECTIFICATIVAS);
        }
        jdbc.sql("""
                UPDATE factura_emitida SET estado = 'ANULADA', anulada = :m, anulada_por = :u, motivo_anulacion = :mo
                 WHERE entidad_id = :e AND id = :id""")
                .param("m", cadena.momento().atOffset(ZoneOffset.UTC)).param("u", usuario()).param("mo", motivo.strip())
                .param("e", entidad).param("id", id).update();
        libro.anulacion(cadena, id, new RegistroXml.Anulacion(f.identificacion(), !altaAceptada(entidad, id), false));
        auditor.registrar("factura.anular", "factura_emitida", id, Map.of("numero", f.numero()));
        return ver(id);
    }

    /** Vuelve a enviar lo que Hacienda rechazó o aceptó con errores, una vez corregida la causa. */
    @Transactional
    public FacturaDetalle reenviar(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Cadena cadena = libro.abrir(entidad);
        Factura f = buscar(entidad, id);
        FacturaDetalle.Registro ultimo = registros(entidad, id).getLast();
        if (ultimo.estado() == EstadoEnvioFactura.PENDIENTE) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_SIN_RESPUESTA);
        }
        if (!reenviable(ultimo.estado())) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_NO_RECHAZADA);
        }
        boolean rechazado = ultimo.estado() == EstadoEnvioFactura.RECHAZADO;
        boolean conAlta = altaAceptada(entidad, id);
        if (ultimo.anulacion()) {
            libro.anulacion(cadena, id, new RegistroXml.Anulacion(f.identificacion(), !conAlta, rechazado));
        } else {
            IdFactura rectifica = f.rectifica() == null ? null : buscar(entidad, f.rectifica()).identificacion();
            // El nombre es el de hoy: un nombre mal escrito en la configuración es causa habitual de rechazo.
            String nombre = emisor(entidad).map(Emisor::nombre).orElse(f.emisorNombre());
            libro.alta(cadena, id, alta(f, nombre, lineas(entidad, id), rectifica, true,
                    !rechazado ? null : conAlta ? "S" : "X"));
        }
        auditor.registrar("factura.reenviar", "factura_emitida", id, Map.of("numero", f.numero()));
        return ver(id);
    }

    /** Hacienda tiene registrada la factura (alguna de sus altas se aceptó). */
    private boolean altaAceptada(UUID entidad, UUID factura) {
        return registros(entidad, factura).stream().anyMatch(r -> !r.anulacion() && aceptada(r.estado()));
    }

    private static void exigirVigente(Factura f) {
        if (f.estado() == EstadoFactura.ANULADA) {
            throw new ExcepcionNegocio(CodigoError.FACTURA_ANULADA);
        }
    }

    private static UUID usuario() {
        return ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
    }

    private static List<FacturaDetalle.Linea> limpiar(List<DatosLineaFactura> lineas) {
        for (int i = 0; i < lineas.size(); i++) {
            if (lineas.get(i).base().signum() == 0) {
                throw ExcepcionNegocio.campoInvalido("lineas[" + i + "].base", "El importe no puede ser 0.");
            }
        }
        return lineas.stream().map(l -> new FacturaDetalle.Linea(l.descripcion().strip(), l.base().setScale(2),
                l.tratamiento())).toList();
    }

    private static DatosDestinatario limpiar(DatosDestinatario d) {
        if (!Identificadores.esNifValido(d.nif())) {
            throw ExcepcionNegocio.campoInvalido("destinatario.nif", "El NIF no es correcto.");
        }
        return new DatosDestinatario(d.nombre().strip(), Identificadores.normalizarDocumento(d.nif()),
                d.domicilio().strip());
    }

    // --- PDF, estado y declaración ---------------------------------------------------------------

    @Transactional
    public Descarga pdf(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (!limitador.permitir("facturacion-pdf:" + usuario(), DESCARGAS_POR_MINUTO)) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        Factura f = buscar(entidad, id);
        String rectifica = f.rectifica() == null ? null : buscar(entidad, f.rectifica()).numero();
        byte[] logo = entidades.detalle(entidad).map(this::logo).orElse(null);
        byte[] pdf = FacturaPdf.generar(f, cifrador.descifrar(f.nifCifrado()), cifrador.descifrar(f.domicilioCifrado()),
                lineas(entidad, id), rectifica, logo, propiedades.entorno());
        auditor.registrar("factura.pdf", "factura_emitida", id, Map.of("numero", f.numero()));
        return new Descarga(pdf, f.numero() + ".pdf");
    }

    private byte[] logo(EntidadDetalle entidad) {
        if (entidad.logoFicheroId() == null) {
            return null;
        }
        return ficheros.paraAdjuntar(entidad.logoFicheroId()).map(f -> {
            try (InputStream entrada = f.abrir().get()) {
                return entrada.readAllBytes();
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }).orElse(null);
    }

    @Transactional(readOnly = true)
    public EstadoFacturacion estado() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        boolean pruebas = propiedades.entorno() == PropiedadesFacturacion.Entorno.PRUEBAS;
        boolean completos = emisor(entidad).isPresent();
        return jdbc.sql("""
                SELECT c.ultimo_envio, c.incidencia,
                       (SELECT count(*) FROM factura_registro r WHERE r.entidad_id = c.entidad_id
                           AND r.entorno = c.entorno AND r.estado = 'PENDIENTE') AS pendientes,
                       (SELECT count(*) FROM factura_registro r WHERE r.entidad_id = c.entidad_id
                           AND r.entorno = c.entorno AND r.estado = 'RECHAZADO'
                           AND NOT EXISTS (SELECT 1 FROM factura_registro s WHERE s.entidad_id = r.entidad_id
                                              AND s.factura_id = r.factura_id AND s.secuencia > r.secuencia)) AS rechazados
                  FROM factura_cadena c WHERE c.entidad_id = :e AND c.entorno = :t""")
                .param("e", entidad).param("t", libro.entorno())
                .query((rs, n) -> new EstadoFacturacion(pruebas, completos, rs.getLong("pendientes"),
                        rs.getLong("rechazados"), instante(rs, "ultimo_envio"), rs.getString("incidencia")))
                .optional().orElseGet(() -> new EstadoFacturacion(pruebas, completos, 0, 0, null, null));
    }

    public DeclaracionResponsable declaracion() {
        PropiedadesFacturacion.Productor p = propiedades.productor();
        return new DeclaracionResponsable(PropiedadesFacturacion.NOMBRE_SISTEMA, propiedades.idSistema(),
                propiedades.version(), p.nombre(), p.nif(), p.direccion(), p.fecha(), p.lugar());
    }
}
